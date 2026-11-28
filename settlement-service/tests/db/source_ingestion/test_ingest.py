"""수집 실행: 원천 거래, 빈틈·확정 위치, 멱등, 오류 분류, 잠금, 성능 (BR1~BR4, BR3.5, NFR7.25~NFR7.33, NFR3.9).

실제 MySQL 정산 격리 스키마와 기존 스키마 대역(`_src`)이 필요합니다.
"""

from __future__ import annotations

import logging
import threading
import time
from datetime import UTC, datetime
from typing import Any

import pytest
from sqlalchemy import event, text
from sqlalchemy.engine import Engine
from sqlalchemy.exc import ProgrammingError

from settlement.source_ingestion.ingest import IngestionAborted, run_once

from .conftest import payment_completed, scalar, status_changed

pytestmark = pytest.mark.db


def count(engine: Engine, table: str, where: str = "1=1", **params: Any) -> int:
    return int(scalar(engine, f"SELECT COUNT(*) FROM `{table}` WHERE {where}", **params))  # noqa: S608  시험 고정값


def position(engine: Engine) -> tuple[int, int]:
    with engine.connect() as connection:
        row = connection.execute(
            text("SELECT committed_position, scanned_position FROM ingestion_state WHERE id = 1")
        ).one()
    return int(row[0]), int(row[1])


def test_payment_completed_creates_source_transaction_with_fixed_rate(
    db_engine, outbox, run, rate
) -> None:
    sent = outbox("PAYMENT_COMPLETED", payment_completed())
    result = run()
    assert result.applied == 1
    with db_engine.connect() as connection:
        row = connection.execute(
            text(
                "SELECT payment_id, reservation_id, accommodation_id, host_id, check_out_date, amount, paid_at, "
                "commission_rate_version_id, commission_rate_basis_points, origin, source_event_id "
                "FROM source_transaction"
            )
        ).one()
    assert row[:6] == (501, 101, 11, 21, datetime(2026, 12, 3).date(), 100000)
    assert row[6] == datetime(2026, 11, 30, 3, 0, 0)
    assert row[7:] == (rate.id, 1000, "EVENT", sent["event_id"])
    assert position(db_engine) == (sent["sequence"], sent["sequence"])


def test_rerun_changes_nothing(db_engine, outbox, run, rate) -> None:
    outbox("PAYMENT_COMPLETED", payment_completed())
    outbox("RESERVATION_STATUS_CHANGED", status_changed())
    run()
    before = (
        count(db_engine, "source_transaction"),
        count(db_engine, "processed_event"),
        position(db_engine),
    )
    again = run()
    assert again.read == 0 and again.applied == 0
    assert (
        count(db_engine, "source_transaction"),
        count(db_engine, "processed_event"),
        position(db_engine),
    ) == before
    assert count(db_engine, "reservation_status_history") == 1


def test_same_payment_from_another_event_is_duplicate_or_conflict(
    db_engine, outbox, run, rate
) -> None:
    outbox("PAYMENT_COMPLETED", payment_completed())
    outbox("PAYMENT_COMPLETED", payment_completed())
    outbox("PAYMENT_COMPLETED", payment_completed(amount=90000))
    result = run()
    assert (result.applied, result.duplicate, result.quarantined) == (1, 1, 1)
    assert count(db_engine, "source_transaction") == 1
    assert scalar(db_engine, "SELECT amount FROM source_transaction") == 100000
    assert (
        scalar(
            db_engine,
            "SELECT detail FROM quarantined_event WHERE reason_code = 'SOURCE_TRANSACTION_MISMATCH'",
        )
        == "amount"
    )


def test_payment_without_effective_rate_is_conflict(db_engine, outbox, run) -> None:
    outbox("PAYMENT_COMPLETED", payment_completed())
    result = run()
    assert result.quarantined == 1
    assert (
        scalar(db_engine, "SELECT CONCAT(kind, ':', reason_code) FROM quarantined_event")
        == "CONFLICT:NO_COMMISSION_RATE"
    )
    assert count(db_engine, "source_transaction") == 0


def test_unknown_event_type_is_ignored_and_position_moves(db_engine, outbox, run) -> None:
    sent = outbox("SOMETHING_NEW", {"anything": 1})
    result = run()
    assert result.ignored == 1
    assert scalar(db_engine, "SELECT outcome FROM processed_event") == "IGNORED"
    assert position(db_engine) == (sent["sequence"], sent["sequence"])


def test_pending_gap_holds_committed_position_then_resolves(db_engine, outbox, run, rate) -> None:
    first = outbox("RESERVATION_STATUS_CHANGED", status_changed(101), sequence=1)
    outbox("RESERVATION_STATUS_CHANGED", status_changed(103), sequence=3)
    result = run()
    assert result.new_gaps == 1
    assert position(db_engine) == (first["sequence"], 3)
    assert scalar(db_engine, "SELECT status FROM outbox_gap WHERE sequence = 2") == "PENDING"

    outbox("RESERVATION_STATUS_CHANGED", status_changed(102), sequence=2)
    run()
    assert (
        scalar(
            db_engine, "SELECT CONCAT(status, ':', resolution) FROM outbox_gap WHERE sequence = 2"
        )
        == "RESOLVED:EVENT_ARRIVED"
    )
    assert position(db_engine) == (3, 3)
    assert count(db_engine, "reservation_status_history") == 3


def test_expired_gap_lets_position_pass_and_late_event_still_resolves(
    db_engine, outbox, run
) -> None:
    outbox("RESERVATION_STATUS_CHANGED", status_changed(101), sequence=1)
    outbox("RESERVATION_STATUS_CHANGED", status_changed(103), sequence=3)
    run(gap_wait_seconds=1)
    time.sleep(1.2)
    run(gap_wait_seconds=1)
    assert scalar(db_engine, "SELECT status FROM outbox_gap WHERE sequence = 2") == "EXPIRED"
    assert position(db_engine) == (3, 3)

    outbox("RESERVATION_STATUS_CHANGED", status_changed(102), sequence=2)
    run(gap_wait_seconds=1)
    assert (
        scalar(
            db_engine, "SELECT CONCAT(status, ':', resolution) FROM outbox_gap WHERE sequence = 2"
        )
        == "RESOLVED:EVENT_ARRIVED"
    )
    assert count(db_engine, "reservation_status_history", "reservation_id = 102") == 1


def test_new_events_keep_flowing_while_position_waits_at_gap(db_engine, outbox, run) -> None:
    outbox("RESERVATION_STATUS_CHANGED", status_changed(1), sequence=1)
    for reservation in range(3, 603):
        outbox("RESERVATION_STATUS_CHANGED", status_changed(reservation), sequence=reservation)
    run()
    assert position(db_engine) == (1, 501)
    run()
    assert position(db_engine) == (1, 602)
    assert count(db_engine, "processed_event") == 601


def test_run_after_waiting_for_lock_sees_previous_run(
    db_engine, outbox, settings, session_factory, rate
) -> None:
    outbox("PAYMENT_COMPLETED", payment_completed())
    holder = session_factory()
    holder.execute(
        text("SELECT name FROM settlement_lock WHERE name = 'source_ingestion' FOR UPDATE")
    )
    results: list[Any] = []
    waiter = threading.Thread(target=lambda: results.append(run_once(session_factory, settings)))
    waiter.start()
    time.sleep(0.5)
    first = (
        run_once  # 잠금을 쥔 채로는 실행할 수 없으므로, 잠금을 놓은 뒤 기다리던 실행이 처리합니다.
    )
    del first
    holder.rollback()
    holder.close()
    waiter.join(10)
    assert results and results[0].applied == 1
    second = run_once(session_factory, settings)
    assert second.applied == 0 and count(db_engine, "source_transaction") == 1


def test_lock_busy_skips_the_run(db_engine, outbox, settings, session_factory, caplog) -> None:
    outbox("RESERVATION_STATUS_CHANGED", status_changed())
    holder = session_factory()
    holder.execute(
        text("SELECT name FROM settlement_lock WHERE name = 'source_ingestion' FOR UPDATE")
    )
    caplog.set_level(logging.INFO, logger="settlement.source_ingestion")
    try:
        started = time.monotonic()
        result = run_once(session_factory, settings)
        waited = time.monotonic() - started
    finally:
        holder.rollback()
        holder.close()
    assert result.skipped == "lock_busy"
    assert 4.5 <= waited < 10
    assert count(db_engine, "processed_event") == 0
    assert any(
        "source_ingestion.skipped reason=lock_busy" in r.getMessage() for r in caplog.records
    )
    with db_engine.connect() as connection:
        assert (
            connection.execute(text("SELECT @@SESSION.innodb_lock_wait_timeout")).scalar()
            == connection.execute(text("SELECT @@GLOBAL.innodb_lock_wait_timeout")).scalar()
        )


def test_concurrent_runs_do_not_duplicate(
    db_engine, outbox, settings, session_factory, rate
) -> None:
    for index in range(20):
        outbox(
            "PAYMENT_COMPLETED",
            payment_completed(reservation_id=1000 + index, payment_id=2000 + index),
        )
    results: list[Any] = []
    threads = [
        threading.Thread(target=lambda: results.append(run_once(session_factory, settings)))
        for _ in range(2)
    ]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join(30)
    assert sum(r.applied for r in results) == 20
    assert count(db_engine, "source_transaction") == 20
    assert count(db_engine, "processed_event") == 20


def test_malformed_event_is_quarantined_and_others_continue(db_engine, outbox, run, rate) -> None:
    bad = outbox("PAYMENT_COMPLETED", payment_completed(amount=2**31))
    outbox("PAYMENT_COMPLETED", payment_completed(reservation_id=102, payment_id=502))
    result = run()
    assert (result.quarantined, result.applied) == (1, 1)
    row = scalar(
        db_engine,
        "SELECT CONCAT(kind, ':', reason_code, ':', detail) FROM quarantined_event WHERE event_id = :id",
        id=bad["event_id"],
    )
    assert row == "MALFORMED:INVALID_FIELD:amount:int_range"
    assert "2147483648" not in row
    assert position(db_engine)[0] == 2


def test_data_error_quarantines_only_that_event(db_engine, outbox, run, rate) -> None:
    # 형식 검사를 통과하지만 저장에서 실패하는 값: 상태 문자열 20자는 통과, 저장 열은 20자. 대신 원인 열거를 건너뛰게
    # 저장 오류를 이벤트 훅으로 일으킵니다(DataError).
    from sqlalchemy.exc import DataError

    outbox("RESERVATION_STATUS_CHANGED", status_changed(101))
    outbox("RESERVATION_STATUS_CHANGED", status_changed(102))

    def fail_first(conn, cursor, statement, parameters, context, executemany):  # type: ignore[no-untyped-def]
        if statement.startswith("INSERT INTO reservation_status_history") and not getattr(
            fail_first, "done", False
        ):
            fail_first.done = True  # type: ignore[attr-defined]
            raise DataError(statement, parameters, Exception("Data too long"))

    event.listen(db_engine, "before_cursor_execute", fail_first)
    try:
        result = run()
    finally:
        event.remove(db_engine, "before_cursor_execute", fail_first)
    assert (result.quarantined, result.applied, result.unexpected) == (1, 1, 1)
    assert scalar(db_engine, "SELECT reason_code FROM quarantined_event") == "UNEXPECTED_ERROR"
    assert count(db_engine, "reservation_status_history") == 1
    assert position(db_engine)[0] == 2


def test_programming_error_rolls_back_whole_run(db_engine, outbox, run, caplog) -> None:
    outbox("RESERVATION_STATUS_CHANGED", status_changed(101))

    def fail(conn, cursor, statement, parameters, context, executemany):  # type: ignore[no-untyped-def]
        if statement.startswith("INSERT INTO reservation_status_history"):
            raise ProgrammingError(statement, parameters, Exception("denied"))

    caplog.set_level(logging.INFO, logger="settlement.source_ingestion")
    event.listen(db_engine, "before_cursor_execute", fail)
    try:
        with pytest.raises(ProgrammingError):
            run()
    finally:
        event.remove(db_engine, "before_cursor_execute", fail)
    assert count(db_engine, "processed_event") == 0
    assert position(db_engine) == (0, 0)
    assert any(
        "source_ingestion.failed stage=process error=ProgrammingError" in r.getMessage()
        for r in caplog.records
    )
    assert run().applied == 1


def test_too_many_unexpected_errors_abort_the_run(db_engine, outbox, run) -> None:
    from sqlalchemy.exc import DataError

    for reservation in range(101, 108):
        outbox("RESERVATION_STATUS_CHANGED", status_changed(reservation))

    def fail(conn, cursor, statement, parameters, context, executemany):  # type: ignore[no-untyped-def]
        if statement.startswith("INSERT INTO reservation_status_history"):
            raise DataError(statement, parameters, Exception("bad"))

    event.listen(db_engine, "before_cursor_execute", fail)
    try:
        with pytest.raises(IngestionAborted):
            run()
    finally:
        event.remove(db_engine, "before_cursor_execute", fail)
    assert count(db_engine, "quarantined_event") == 0
    assert position(db_engine) == (0, 0)


def test_run_log_has_counts_and_no_payload_values(db_engine, outbox, run, caplog) -> None:
    outbox("PAYMENT_COMPLETED", payment_completed(amount=-5, hostId=987654))
    caplog.set_level(logging.INFO, logger="settlement.source_ingestion")
    run()
    messages = [r.getMessage() for r in caplog.records if r.name == "settlement.source_ingestion"]
    assert any(
        m.startswith("source_ingestion.run read=1 applied=0 duplicate=0 ignored=0 quarantined=1")
        for m in messages
    )
    assert any(m.startswith("source_ingestion.attention") for m in messages)
    assert not any("987654" in m or "-5" in m for m in messages)


def test_five_hundred_events_within_ten_seconds(db_engine, outbox, run, rate) -> None:
    for index in range(500):
        outbox(
            "PAYMENT_COMPLETED",
            payment_completed(reservation_id=10_000 + index, payment_id=20_000 + index),
        )
    started = time.monotonic()
    result = run()
    elapsed = time.monotonic() - started
    print(f"[perf] ingestion 500 events: {elapsed * 1000:.0f}ms (limit 10000ms)")
    assert result.applied == 500
    assert elapsed < 10


def test_occurred_at_is_utc(db_engine, outbox, run) -> None:
    outbox(
        "RESERVATION_STATUS_CHANGED",
        status_changed(),
        occurred_at=datetime(2026, 11, 30, 14, 59, 59, tzinfo=UTC),
    )
    run()
    assert scalar(db_engine, "SELECT occurred_at FROM reservation_status_history") == datetime(
        2026, 11, 30, 14, 59, 59
    )
