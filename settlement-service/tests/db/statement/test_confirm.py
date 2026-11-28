"""확정과 확정 전 대사 점검 (BR4, BR8, FR17, FR19.4, 사람 결정 Q1, NFR7.39). 실제 MySQL이 필요합니다."""

from __future__ import annotations

from datetime import date

import pytest
from sqlalchemy import select

from settlement.source_ingestion.settings import IngestionSettings
from settlement.statement import service
from settlement.statement.models import SettlementStatement, StatementStatusHistory

from .conftest import ADMIN, NOV

pytestmark = pytest.mark.db


def do_confirm(factory, stmt, *, version=None, reason=None, ingestion=None):
    with factory() as session, session.begin():
        return service.confirm(
            session,
            stmt.id,
            expected_version=stmt.version if version is None else version,
            actor=ADMIN,
            override_reason=reason,
            ingestion=ingestion,
        )


@pytest.mark.parametrize(
    ("amount", "refunded", "expected"),
    [(100000, 0, "PAYOUT_PENDING"), (100000, 100000, "NO_ACTION_REQUIRED")],
)
def test_confirm_sets_status_by_sign(
    factory, tx, refund, generate, statement, amount, refunded, expected
) -> None:
    t = tx(amount)
    if refunded:
        refund(t, refunded)
    generate()
    confirmed = do_confirm(factory, statement())
    assert confirmed.status == expected
    assert confirmed.confirmed_by == "admin-1"
    with factory() as session:
        history = session.scalars(
            select(StatementStatusHistory).where(StatementStatusHistory.cause == "CONFIRMED")
        ).one()
    assert (history.from_status, history.to_status, history.actor_id) == (
        "DRAFT",
        expected,
        "admin-1",
    )
    assert history.warnings == {"related": {}, "global": {"INGESTION_NOT_CONFIGURED": 1}}


def test_version_mismatch_and_not_draft_are_409(factory, tx, generate, statement) -> None:
    tx()
    generate()
    stmt = statement()
    with pytest.raises(service.StatementError) as caught:
        do_confirm(factory, stmt, version=stmt.version + 1)
    assert caught.value.code == "STATEMENT_VERSION_CONFLICT"
    do_confirm(factory, stmt)
    again = statement()
    with pytest.raises(service.StatementError) as caught:
        do_confirm(factory, again)
    assert caught.value.code == "INVALID_STATUS"


def test_stale_draft_is_rejected_until_regenerated(
    factory, tx, refund, generate, statement
) -> None:
    t = tx()
    generate()
    refund(t, 10000)
    with pytest.raises(service.StatementError) as caught:
        do_confirm(factory, statement())
    assert (caught.value.code, caught.value.details) == (
        "STATEMENT_STALE",
        {"reasons": ["UNREFLECTED_REFUND"]},
    )
    tx(5000)
    with pytest.raises(service.StatementError) as caught:
        do_confirm(factory, statement())
    assert caught.value.details == {"reasons": ["UNLINED_TRANSACTION", "UNREFLECTED_REFUND"]}
    generate()
    assert do_confirm(factory, statement()).total_amount == 81000 + 4500


def test_negative_total_is_confirmed_as_recovery_pending(
    factory, tx, refund, generate, statement, pay, reflect
) -> None:
    # FR19.4: 11월 항목 30,000(수수료 0%) + 10월에서 이월된 −90,000 → −60,000
    october = tx(100000)
    generate()
    do_confirm(factory, statement())
    pay(statement())
    refund(october, 100000)
    reflect()  # 11월 정산서가 아직 없음 → 이월 대기
    tx(30000, check_out=date(2025, 11, 5), basis_points=0)
    generate(NOV)
    november = statement(month=NOV)
    assert (november.line_total, november.adjustment_total, november.total_amount) == (
        30000,
        -90000,
        -60000,
    )
    assert do_confirm(factory, november).status == "RECOVERY_PENDING"


def test_related_warning_requires_reason(factory, tx, generate, statement, quarantine) -> None:
    tx()
    generate()
    quarantine({"accommodationId": 11, "hostId": 21})
    quarantine({"accommodationId": 99, "hostId": 21})  # 다른 숙소: 관련 아님
    with pytest.raises(service.StatementError) as caught:
        do_confirm(factory, statement())
    assert caught.value.code == "RECONCILIATION_WARNING"
    kinds = [
        (w["type"], w["scope"], w["count"]) for w in caught.value.details["reconciliationWarnings"]
    ]
    assert ("QUARANTINED_MALFORMED", "RELATED", 1) in kinds
    confirmed = do_confirm(factory, statement(), reason="  결제 금액 확인 완료  ")
    assert (
        confirmed.confirm_override_reason == "  결제 금액 확인 완료  "
    )  # API가 앞뒤 공백을 뺌(시험은 서비스 직접)
    with factory() as session:
        history = session.scalars(
            select(StatementStatusHistory).where(StatementStatusHistory.cause == "CONFIRMED")
        ).one()
    assert history.warnings["related"] == {"QUARANTINED_MALFORMED": 1}
    assert history.reason


def test_quarantine_found_through_reservation_and_attribution_review(
    factory, tx, generate, statement, quarantine, review
) -> None:
    t = tx()
    generate()
    quarantine({"amount": "x"}, reservation_id=t.reservation_id, kind="HELD")
    review(11)
    review(None)  # 숙소를 알 수 없음 → 전역
    with pytest.raises(service.StatementError) as caught:
        do_confirm(factory, statement())
    found = {
        (w["type"], w["scope"]): w["count"] for w in caught.value.details["reconciliationWarnings"]
    }
    assert found[("QUARANTINED_HELD", "RELATED")] == 1
    assert found[("ATTRIBUTION_REVIEW", "RELATED")] == 1
    assert found[("ATTRIBUTION_REVIEW", "GLOBAL")] == 1


def test_global_warnings_do_not_block(factory, tx, generate, statement, quarantine, review) -> None:
    tx()
    generate()
    quarantine({"amount": "x"})  # 숙소를 알 수 없음
    review(None)
    confirmed = do_confirm(factory, statement())
    assert confirmed.status == "PAYOUT_PENDING"
    assert confirmed.confirm_override_reason is None


def test_reconciliation_unavailable_is_503(factory, tx, generate, statement) -> None:
    tx()
    generate()
    broken = IngestionSettings(source_schema="yeogi_verify_missing_schema")
    with pytest.raises(service.StatementError) as caught:
        do_confirm(factory, statement(), ingestion=broken)
    assert (caught.value.status, caught.value.code) == (503, "RECONCILIATION_UNAVAILABLE")
    with factory() as session:
        assert session.get(SettlementStatement, statement().id).status == "DRAFT"


def test_adjustment_only_statement_can_be_confirmed(
    factory, tx, refund, generate, statement, pay, reflect
) -> None:
    # FR18.5 예시: 10월 지급 완료, 11월 거래 없음, 10월 예약 11월 전액 환불 → 11월 −90,000 하나, 회수 대기
    october = tx(100000)
    generate()
    do_confirm(factory, statement())
    pay(statement())
    refund(october, 100000)
    reflect()
    generate(NOV)
    november = statement(month=NOV)
    assert (november.line_total, november.total_amount) == (0, -90000)
    assert do_confirm(factory, november).status == "RECOVERY_PENDING"
