"""사건 처리: 환불·만료·초기 반영·보류 (BR3.2, BR3.4, BR5, BR6, BR7, NFR2.1, NFR7.32). 실제 MySQL이 필요합니다."""

from __future__ import annotations

from datetime import UTC, datetime
from typing import Any

import pytest
from sqlalchemy.engine import Engine

from .conftest import payment_completed, payment_refunded, scalar, status_changed

pytestmark = pytest.mark.db


def count(engine: Engine, sql: str, **params: Any) -> int:
    return int(scalar(engine, sql, **params))


def quarantine(engine: Engine) -> list[str]:
    from sqlalchemy import text

    with engine.connect() as connection:
        rows = connection.execute(
            text(
                "SELECT CONCAT(kind, ':', reason_code, ':', status) FROM quarantined_event ORDER BY id"
            )
        ).scalars()
        return list(rows)


def backfill(
    reservation_id: int = 301, status: str = "CONFIRMED", **overrides: Any
) -> dict[str, Any]:
    body: dict[str, Any] = {
        "reservationId": reservation_id,
        "checkOutDate": "2026-12-10",
        "paymentId": 801,
        "amount": 80000,
        "paidAt": "2026-10-01T00:00:00Z",
        "canceled": False,
        "backfilledRefundAmount": 0,
        "attribution": {"status": status, "accommodationId": 11, "hostId": 21, "issues": []},
    }
    body.update(overrides)
    return body


# ---------- 환불 (BR5) ----------


def test_refund_is_applied_once_per_refund_id(db_engine, outbox, run, rate) -> None:
    outbox("PAYMENT_COMPLETED", payment_completed())
    outbox("PAYMENT_REFUNDED", payment_refunded(refundAmount=40000))
    outbox("PAYMENT_REFUNDED", payment_refunded(refundAmount=40000))
    outbox("PAYMENT_REFUNDED", payment_refunded(refundAmount=30000))
    result = run()
    assert (result.applied, result.duplicate, result.quarantined) == (2, 1, 1)
    assert count(db_engine, "SELECT COUNT(*) FROM source_refund") == 1
    assert quarantine(db_engine) == ["CONFLICT:REFUND_MISMATCH:OPEN"]


def test_refund_before_payment_is_held_then_applied(db_engine, outbox, run, rate) -> None:
    outbox("PAYMENT_REFUNDED", payment_refunded(), sequence=2)
    first = run()
    assert first.held == 1
    assert quarantine(db_engine) == ["HELD:PAYMENT_NOT_INGESTED:OPEN"]
    outbox("PAYMENT_COMPLETED", payment_completed(), sequence=1)
    run()
    assert count(db_engine, "SELECT COUNT(*) FROM source_refund") == 1
    assert quarantine(db_engine) == ["HELD:PAYMENT_NOT_INGESTED:RESOLVED"]
    assert scalar(db_engine, "SELECT resolved_by FROM quarantined_event") == "system"
    assert scalar(db_engine, "SELECT outcome FROM processed_event WHERE sequence = 2") == "APPLIED"


def test_refund_for_backfill_without_payment_is_conflict(db_engine, outbox, run, rate) -> None:
    outbox(
        "SETTLEMENT_BACKFILLED",
        backfill(301, paymentId=None, amount=None, paidAt=None, backfilledRefundAmount=None),
    )
    outbox("PAYMENT_REFUNDED", payment_refunded(reservation_id=301, payment_id=801))
    run()
    assert quarantine(db_engine) == ["CONFLICT:REFUND_WITHOUT_PAYMENT:OPEN"]


def test_refund_reservation_mismatch_is_conflict(db_engine, outbox, run, rate) -> None:
    outbox("PAYMENT_COMPLETED", payment_completed())
    outbox("PAYMENT_REFUNDED", payment_refunded(reservation_id=999))
    run()
    assert quarantine(db_engine) == ["CONFLICT:RESERVATION_MISMATCH:OPEN"]


def test_refund_before_operation_start_is_conflict(db_engine, outbox, run, rate) -> None:
    outbox("PAYMENT_COMPLETED", payment_completed())
    outbox("PAYMENT_COMPLETED", payment_completed(reservation_id=102, payment_id=502))
    outbox("PAYMENT_REFUNDED", payment_refunded(canceledAt="2026-11-30T23:59:59Z"))
    outbox(
        "PAYMENT_REFUNDED",
        payment_refunded(
            reservation_id=102, payment_id=502, refund_id=702, canceledAt="2026-12-01T00:00:00Z"
        ),
    )
    run(operation_started_at=datetime(2026, 12, 1, tzinfo=UTC))
    assert quarantine(db_engine) == ["CONFLICT:REFUND_BEFORE_OPERATION_START:OPEN"]
    assert count(db_engine, "SELECT COUNT(*) FROM source_refund WHERE refund_id = 702") == 1


def test_cumulative_refund_may_equal_but_not_exceed_payment(db_engine, outbox, run, rate) -> None:
    outbox("PAYMENT_COMPLETED", payment_completed(amount=2**31 - 1))
    outbox("PAYMENT_REFUNDED", payment_refunded(refundAmount=2**31 - 2))
    outbox("PAYMENT_REFUNDED", payment_refunded(refund_id=702, refundAmount=1))
    outbox("PAYMENT_REFUNDED", payment_refunded(refund_id=703, refundAmount=1))
    result = run()
    assert result.applied == 3
    assert quarantine(db_engine) == ["CONFLICT:REFUND_EXCEEDS_PAYMENT:OPEN"]
    assert count(db_engine, "SELECT SUM(refund_amount) FROM source_refund") == 2**31 - 1


# ---------- 만료·이력 (BR6) ----------


def test_unpaid_expiry_is_recorded_without_source_transaction(db_engine, outbox, run) -> None:
    outbox("RESERVATION_EXPIRED", {"reservationId": 401, "cancelType": "UNPAID_EXPIRED"})
    outbox("RESERVATION_EXPIRED", {"reservationId": 401, "cancelType": "UNPAID_EXPIRED"})
    result = run()
    assert (result.applied, result.duplicate) == (1, 1)
    assert count(db_engine, "SELECT COUNT(*) FROM unpaid_expiry") == 1
    assert count(db_engine, "SELECT COUNT(*) FROM source_transaction") == 0


def test_expiry_of_paid_reservation_is_conflict(db_engine, outbox, run, rate) -> None:
    outbox("PAYMENT_COMPLETED", payment_completed())
    outbox("RESERVATION_EXPIRED", {"reservationId": 101, "cancelType": "UNPAID_EXPIRED"})
    run()
    assert quarantine(db_engine) == ["CONFLICT:EXPIRED_BUT_PAID:OPEN"]
    assert count(db_engine, "SELECT COUNT(*) FROM source_transaction") == 1


# ---------- 초기 반영 (BR7) ----------


def test_confirmed_backfill_creates_backfill_transaction(db_engine, outbox, run, rate) -> None:
    outbox("SETTLEMENT_BACKFILLED", backfill(backfilledRefundAmount=30000))
    run()
    got = scalar(
        db_engine,
        "SELECT CONCAT(origin, ':', amount, ':', backfilled_refund_amount, ':', commission_rate_version_id) "
        "FROM source_transaction",
    )
    assert got == f"BACKFILL:80000:30000:{rate.id}"
    assert scalar(db_engine, "SELECT has_payment FROM backfill_marker") == 1


def test_confirmed_backfill_without_payment_is_recorded_only(db_engine, outbox, run) -> None:
    outbox(
        "SETTLEMENT_BACKFILLED",
        backfill(paymentId=None, amount=None, paidAt=None, backfilledRefundAmount=None),
    )
    result = run()
    assert result.applied == 1
    assert count(db_engine, "SELECT COUNT(*) FROM source_transaction") == 0
    assert scalar(db_engine, "SELECT has_payment FROM backfill_marker") == 0


def test_partial_backfill_payment_is_malformed(db_engine, outbox, run, rate) -> None:
    outbox("SETTLEMENT_BACKFILLED", backfill(paidAt=None))
    run()
    assert quarantine(db_engine) == ["MALFORMED:INCOMPLETE_PAYMENT:OPEN"]


def test_needs_review_backfill_goes_to_attribution_review(db_engine, outbox, run) -> None:
    outbox(
        "SETTLEMENT_BACKFILLED",
        backfill(
            attribution={
                "status": "NEEDS_REVIEW",
                "accommodationId": None,
                "hostId": None,
                "issues": ["MISSING_HOST_LINK"],
            },
        ),
    )
    run()
    assert count(db_engine, "SELECT COUNT(*) FROM source_transaction") == 0
    got = scalar(
        db_engine, "SELECT CONCAT(reservation_id, ':', issues, ':', status) FROM attribution_review"
    )
    assert got == "301:MISSING_HOST_LINK:OPEN"


def test_needs_review_without_issues_is_malformed(db_engine, outbox, run) -> None:
    outbox("SETTLEMENT_BACKFILLED", backfill(attribution={"status": "NEEDS_REVIEW", "issues": []}))
    run()
    assert quarantine(db_engine) == ["MALFORMED:MISSING_FIELD:OPEN"]


def test_same_backfill_again_is_duplicate_and_different_is_conflict(
    db_engine, outbox, run, rate
) -> None:
    outbox("SETTLEMENT_BACKFILLED", backfill())
    outbox("SETTLEMENT_BACKFILLED", backfill())
    outbox("SETTLEMENT_BACKFILLED", backfill(amount=70000))
    result = run()
    assert (result.applied, result.duplicate, result.quarantined) == (1, 1, 1)
    assert quarantine(db_engine) == ["CONFLICT:BACKFILL_MISMATCH:OPEN"]


# ---------- 보류 (BR3.2, BR3.4) ----------


def test_events_after_malformed_event_of_same_reservation_are_held(
    db_engine, outbox, run, rate
) -> None:
    outbox("PAYMENT_COMPLETED", payment_completed(amount="many"))
    outbox("PAYMENT_REFUNDED", payment_refunded())
    outbox("RESERVATION_STATUS_CHANGED", status_changed(101))
    outbox("PAYMENT_COMPLETED", payment_completed(reservation_id=102, payment_id=502))
    result = run()
    assert (result.quarantined, result.held, result.applied) == (1, 1, 2)
    assert quarantine(db_engine) == [
        "MALFORMED:INVALID_FIELD:OPEN",
        "HELD:RESERVATION_HAS_OPEN_QUARANTINE:OPEN",
    ]


def test_held_event_that_becomes_conflict_keeps_both_rows(db_engine, outbox, run, rate) -> None:
    outbox("PAYMENT_REFUNDED", payment_refunded(reservation_id=301, payment_id=801), sequence=2)
    run()
    outbox(
        "SETTLEMENT_BACKFILLED",
        backfill(301, paymentId=None, amount=None, paidAt=None, backfilledRefundAmount=None),
        sequence=1,
    )
    run()
    assert quarantine(db_engine) == [
        "HELD:PAYMENT_NOT_INGESTED:RESOLVED",
        "CONFLICT:REFUND_WITHOUT_PAYMENT:OPEN",
    ]
    assert scalar(db_engine, "SELECT detail FROM quarantined_event WHERE kind = 'CONFLICT'") == (
        "held_reason=PAYMENT_NOT_INGESTED"
    )
    assert (
        scalar(db_engine, "SELECT outcome FROM processed_event WHERE sequence = 2") == "QUARANTINED"
    )


def test_unsupported_schema_version_is_malformed(db_engine, outbox, run) -> None:
    outbox("RESERVATION_STATUS_CHANGED", status_changed(), schema_version=2)
    run()
    assert quarantine(db_engine) == ["MALFORMED:UNSUPPORTED_SCHEMA_VERSION:OPEN"]
