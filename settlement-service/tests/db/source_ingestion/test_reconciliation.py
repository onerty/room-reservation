"""대사·정산서 쪽 조회·주기 실행 (BR9, BR10.1, NFR6.22, NFR7.29, NFR7.33, NFR7.34, NFR7.38). 실제 MySQL이 필요합니다."""

from __future__ import annotations

import asyncio
import logging
import threading
import time
from datetime import UTC, date, datetime
from typing import Any

import pytest
from sqlalchemy import text
from sqlalchemy.engine import Engine

from settlement.source_ingestion.ingest import run_once
from settlement.source_ingestion.queries import find_refunds_since, find_source_transactions
from settlement.source_ingestion.reconciliation import reconcile
from settlement.source_ingestion.scheduler import IngestionScheduler

from .conftest import payment_completed, payment_refunded, scalar, status_changed

pytestmark = pytest.mark.db

# KST 2026-12-01 23:59:59 = UTC 14:59:59, KST 2026-12-02 00:00:00 = UTC 15:00:00
BEFORE_MIDNIGHT = datetime(2026, 12, 1, 14, 59, 59, tzinfo=UTC)
AT_MIDNIGHT = datetime(2026, 12, 1, 15, 0, 0, tzinfo=UTC)


def source_rows(source_writer: Engine, schema: str, sql: str, **params: Any) -> None:
    with source_writer.begin() as connection:
        connection.execute(text(sql.replace("{s}", f"`{schema}`")), params)


def pay(
    source_writer, schema, outbox, *, reservation_id, payment_id, at, status="COMPLETED"
) -> None:
    source_rows(
        source_writer,
        schema,
        "INSERT INTO {s}.`payment` (id, amount, paid_at, status, reservation_id) VALUES (:p, 100000, :at, :st, :r)",
        p=payment_id,
        at=at.replace(tzinfo=None),
        st=status,
        r=reservation_id,
    )
    outbox(
        "PAYMENT_COMPLETED",
        payment_completed(
            reservation_id=reservation_id,
            payment_id=payment_id,
            paidAt=at.isoformat().replace("+00:00", "Z"),
        ),
        occurred_at=at,
    )


def snapshot(source_writer: Engine, schema: str) -> list[Any]:
    with source_writer.connect() as connection:
        return [
            connection.execute(text(f"SELECT * FROM `{schema}`.`{table}` ORDER BY 1")).all()
            for table in ("settlement_event", "payment", "payment_cancel", "reservation")
        ]


def test_reconciliation_groups_by_kst_date_and_counts_refunded_payment(
    db_engine, session_factory, source_writer, source_schema, settings, outbox, run, rate
) -> None:
    pay(
        source_writer, source_schema, outbox, reservation_id=101, payment_id=501, at=BEFORE_MIDNIGHT
    )
    pay(
        source_writer,
        source_schema,
        outbox,
        reservation_id=102,
        payment_id=502,
        at=AT_MIDNIGHT,
        status="CANCELED",
    )
    source_rows(
        source_writer,
        source_schema,
        "INSERT INTO {s}.`payment_cancel` (id, canceled_at, refund_amount, payment_id) VALUES (701, :at, 100000, 502)",
        at=AT_MIDNIGHT.replace(tzinfo=None),
    )
    outbox(
        "PAYMENT_REFUNDED",
        payment_refunded(
            reservation_id=102,
            payment_id=502,
            refund_id=701,
            refundAmount=100000,
            canceledAt="2026-12-01T15:00:00Z",
        ),
        occurred_at=AT_MIDNIGHT,
    )
    run()
    before = snapshot(source_writer, source_schema)
    with session_factory() as session:
        result = reconcile(session, settings)
    assert result["categories"]["normal"]["payments"] == {
        "2026-12-01": {"source": 1, "settlement": 1},
        "2026-12-02": {"source": 1, "settlement": 1},
    }
    assert result["categories"]["normal"]["refunds"] == {
        "2026-12-02": {"source": 1, "settlement": 1}
    }
    assert result["mismatches"] == []
    assert result["ingestion"]["committedPosition"] == 3
    # 기간(KST 날짜) 매개변수: 12-02 하루만
    with session_factory() as session:
        one_day = reconcile(session, settings, date(2026, 12, 2), date(2026, 12, 2))
    assert list(one_day["categories"]["normal"]["payments"]) == ["2026-12-02"]
    assert one_day["period"]["since"] == "2026-12-01T15:00:00Z"
    # 대사는 기존 표를 바꾸지 않습니다(NFR6.22).
    assert snapshot(source_writer, source_schema) == before


def test_missing_settlement_side_is_mismatch_and_unprocessed_is_counted(
    db_engine, session_factory, source_writer, source_schema, settings, outbox, run
) -> None:
    pay(
        source_writer, source_schema, outbox, reservation_id=101, payment_id=501, at=BEFORE_MIDNIGHT
    )  # 수수료율 없음
    outbox("PAYMENT_COMPLETED", payment_completed(reservation_id=103, payment_id=503, amount="x"))
    outbox("RESERVATION_STATUS_CHANGED", status_changed(9), sequence=9)
    run()
    with session_factory() as session:
        result = reconcile(session, settings)
    assert result["mismatches"] == [
        {"date": "2026-12-01", "type": "payments", "source": 1, "settlement": 0}
    ]
    unprocessed = result["categories"]["unprocessed"]
    assert (unprocessed["conflict"], unprocessed["malformed"], unprocessed["pendingGaps"]) == (
        1,
        1,
        6,
    )


def test_operation_start_excludes_earlier_source_rows(
    session_factory, source_writer, source_schema, settings, outbox, run, rate
) -> None:
    from dataclasses import replace

    pay(
        source_writer, source_schema, outbox, reservation_id=101, payment_id=501, at=BEFORE_MIDNIGHT
    )
    run()
    started = replace(settings, operation_started_at=AT_MIDNIGHT)
    with session_factory() as session:
        result = reconcile(session, started)
    assert result["categories"]["normal"]["payments"] == {}
    assert result["categories"]["backfill"]["source"] == 0


def test_backfill_and_review_categories(
    session_factory, source_writer, source_schema, settings, outbox, run, rate
):
    from dataclasses import replace

    outbox(
        "SETTLEMENT_BACKFILLED",
        {
            "reservationId": 301,
            "checkOutDate": "2026-12-10",
            "attribution": {"status": "NEEDS_REVIEW", "issues": ["MISSING_HOST_LINK"]},
        },
    )
    source_rows(
        source_writer,
        source_schema,
        "INSERT INTO {s}.`reservation` (id, check_out, status) VALUES (301, '2026-12-10', 'RESERVED')",
    )
    source_rows(
        source_writer,
        source_schema,
        "INSERT INTO {s}.`payment` (id, amount, paid_at, status, reservation_id) "
        "VALUES (801, 1, '2026-10-01 00:00:00', 'COMPLETED', 301)",
    )
    # U5: 실패·대기 결제는 확정 결제가 아니므로 초기 반영 대상 수에 들어가지 않습니다(결제 상태 조건).
    source_rows(
        source_writer,
        source_schema,
        "INSERT INTO {s}.`reservation` (id, check_out, status) VALUES "
        "(302, '2026-12-10', 'PENDING'), (303, '2026-12-10', 'PENDING')",
    )
    source_rows(
        source_writer,
        source_schema,
        "INSERT INTO {s}.`payment` (id, amount, paid_at, status, reservation_id) VALUES "
        "(802, 1, '2026-10-01 00:00:00', 'FAILED', 302), (803, 1, '2026-10-01 00:00:00', 'PENDING', 303)",
    )
    run()
    with session_factory() as session:
        result = reconcile(session, replace(settings, operation_started_at=AT_MIDNIGHT))
    assert result["categories"]["backfill"] == {"source": 1, "settlement": 1}
    assert result["categories"]["needsReview"] == {"source": 1, "settlement": 1}


def test_backfill_source_excludes_payments_with_a_payment_completed_event(
    session_factory, source_writer, source_schema, settings, outbox, run, rate
) -> None:
    # U7 BR6.1: 결제 완료 사건이 있는 결제만 빠지고, 환불·상태 변경 사건만 있거나 다른 집계의 같은 ID면 남습니다.
    from dataclasses import replace

    started = replace(settings, operation_started_at=AT_MIDNIGHT)
    source_rows(
        source_writer,
        source_schema,
        "INSERT INTO {s}.`reservation` (id, check_out, status) VALUES "
        "(401, '2026-12-10', 'RESERVED'), (402, '2026-12-10', 'RESERVED'), (403, '2026-12-10', 'RESERVED')",
    )
    source_rows(
        source_writer,
        source_schema,
        "INSERT INTO {s}.`payment` (id, amount, paid_at, status, reservation_id) VALUES "
        "(901, 1, '2026-11-30 00:00:00', 'COMPLETED', 401), (902, 1, '2026-11-30 00:00:00', 'CANCELED', 402), "
        "(903, 1, '2026-11-30 00:00:00', 'COMPLETED', 403)",
    )
    outbox(
        "PAYMENT_COMPLETED", payment_completed(401, 901), aggregate_type="PAYMENT", aggregate_id=901
    )
    outbox(
        "PAYMENT_REFUNDED",
        payment_refunded(402, 902),
        aggregate_type="PAYMENT",
        aggregate_id=902,
    )
    outbox("RESERVATION_STATUS_CHANGED", status_changed(903), aggregate_id=903)
    with session_factory() as session:
        assert reconcile(session, started)["categories"]["backfill"]["source"] == 2


def test_queries_for_statement_side(session_factory, outbox, run, rate) -> None:
    outbox("PAYMENT_COMPLETED", payment_completed())  # 숙소 11·호스트 21·체크아웃 2026-12-10
    outbox("PAYMENT_REFUNDED", payment_refunded(refundAmount=30000))
    run()
    with session_factory() as session:
        found = find_source_transactions(session, 11, 21, date(2026, 12, 1))
        other_month = find_source_transactions(session, 11, 21, date(2026, 11, 1))
        refunds = find_refunds_since(session, 0)
        later = find_refunds_since(session, refunds[0].id)
    assert [(tx.payment_id, tx.amount, tx.refunded_amount) for tx in found] == [
        (501, 100000, 30000)
    ]
    assert other_month == []
    assert [r.refund_amount for r in refunds] == [30000]
    assert later == []


def test_wrong_source_schema_fails_run_then_next_run_recovers(
    db_engine, session_factory, settings, outbox, rate, caplog
) -> None:
    from dataclasses import replace

    outbox("PAYMENT_COMPLETED", payment_completed())
    broken = replace(settings, source_schema="yeogi_verify_missing_schema")
    caplog.set_level(logging.INFO, logger="settlement.source_ingestion")
    with pytest.raises(Exception):  # noqa: B017, PT011  DB 운영 오류(스키마 없음)
        run_once(session_factory, broken)
    assert any(r.getMessage().startswith("source_ingestion.failed") for r in caplog.records)
    assert scalar(db_engine, "SELECT committed_position FROM ingestion_state") == 0
    result = run_once(session_factory, settings)
    assert result.applied == 1


def test_scheduler_skips_overlapping_tick_and_stops(
    session_factory, settings, outbox, rate
) -> None:
    scheduler = IngestionScheduler(session_factory, settings)
    scheduler._running.acquire()  # noqa: SLF001  앞 실행이 진행 중인 상태
    try:
        assert scheduler.tick() is False
    finally:
        scheduler._running.release()  # noqa: SLF001
    outbox("PAYMENT_COMPLETED", payment_completed())
    assert scheduler.tick() is True

    async def lifecycle() -> bool:
        scheduler.start()
        await asyncio.sleep(0.2)
        return await scheduler.stop(timeout=5)

    started = time.monotonic()
    assert asyncio.run(lifecycle()) is True
    assert time.monotonic() - started < 5


def test_scheduler_runs_in_one_process_without_overlap(
    session_factory, settings, outbox, db_engine, rate
) -> None:
    for n in range(50):
        outbox("PAYMENT_COMPLETED", payment_completed(reservation_id=1000 + n, payment_id=5000 + n))
    scheduler = IngestionScheduler(session_factory, settings)
    results: list[bool] = []
    threads = [threading.Thread(target=lambda: results.append(scheduler.tick())) for _ in range(3)]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join()
    assert True in results
    assert scalar(db_engine, "SELECT COUNT(*) FROM source_transaction") == 50


SERIES = "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < {count}) "


def test_ten_thousand_events_reconcile_within_five_seconds(
    db_engine, session_factory, source_writer, source_schema, settings, rate
) -> None:
    """NFR7.28: 사건 1만 건(결제 5천·상태 5천), 원천 거래 5천 건, 원천 쪽 결제 5천 건 대사."""
    with source_writer.begin() as connection:
        connection.execute(text("SET SESSION cte_max_recursion_depth = 10001"))
        connection.execute(
            text(
                f"INSERT INTO `{source_schema}`.`payment` (id, amount, paid_at, status, reservation_id) "
                + SERIES.format(count=5000)
                + "SELECT i, 100, TIMESTAMP('2026-12-01') + INTERVAL i MINUTE, 'COMPLETED', i FROM n"
            )
        )
    # 정산 쪽 행은 시험 준비로 직접 넣습니다(수집 성능은 NFR7.25 시험이 따로 확인).
    with db_engine.begin() as connection:
        connection.execute(text("SET SESSION cte_max_recursion_depth = 10001"))
        connection.execute(
            text(
                "INSERT INTO processed_event (event_id, sequence, event_type, aggregate_type, aggregate_id, "
                "occurred_at, outcome, processed_at) "
                + SERIES.format(count=10000)
                + "SELECT LPAD(i, 36, '0'), i, IF(i <= 5000, 'PAYMENT_COMPLETED', 'RESERVATION_STATUS_CHANGED'), "
                "'RESERVATION', i, TIMESTAMP('2026-12-01') + INTERVAL (IF(i <= 5000, i, i - 5000)) MINUTE, "
                "'APPLIED', NOW(6) FROM n"
            )
        )
        connection.execute(
            text(
                "INSERT INTO source_transaction (payment_id, reservation_id, accommodation_id, host_id, "
                "check_out_date, amount, paid_at, commission_rate_version_id, commission_rate_basis_points, "
                "backfilled_refund_amount, origin, source_event_id, created_at) "
                + SERIES.format(count=5000)
                + "SELECT i, i, 11, 21, '2026-12-10', 100, TIMESTAMP('2026-12-01') + INTERVAL i MINUTE, :rate, "
                "1000, 0, 'EVENT', LPAD(i, 36, '0'), NOW(6) FROM n"
            ),
            {"rate": rate.id},
        )
    with session_factory() as session:
        started = time.monotonic()
        result = reconcile(session, settings)
        elapsed = time.monotonic() - started
    print(f"[perf] reconciliation(사건 10,000·원천 거래 5,000): {elapsed:.3f}s (목표 5s)")
    payments = result["categories"]["normal"]["payments"].values()
    assert sum(v["source"] for v in payments) == 5000
    assert sum(v["settlement"] for v in payments) == 5000
    assert result["mismatches"] == []
    assert elapsed < 5
