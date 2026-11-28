"""초안 생성·갱신 (BR1, BR3, FR14, FR16, FR23.1, NFR3.13, NFR7.41). 실제 MySQL이 필요합니다."""

from __future__ import annotations

import logging
from datetime import UTC, date, datetime

import pytest
from sqlalchemy import event, select

from settlement.statement.generation import lower_bound_month
from settlement.statement.jobs import pending_months
from settlement.statement.models import (
    SettlementLineItem,
    SettlementStatement,
    StatementGenerationRun,
    StatementStatusHistory,
)
from settlement.statement.settings import StatementSettings

from .conftest import NOV, OCT

pytestmark = pytest.mark.db


def lines(factory, statement_id: int) -> list[SettlementLineItem]:
    with factory() as session:
        return list(
            session.scalars(
                select(SettlementLineItem)
                .where(SettlementLineItem.statement_id == statement_id)
                .order_by(SettlementLineItem.id)
            )
        )


def test_fr15_example_generates_expected_line_items(
    factory, tx, refund, generate, statement, rate
) -> None:
    r1 = tx(100000, basis_points=1050)
    tx(33333, basis_points=1050)
    r3 = tx(50000, basis_points=1050)
    refund(r3, 50000)
    result = generate()
    assert (result.created, result.failed, result.completed) == (1, 0, True)
    stmt = statement()
    assert (stmt.status, stmt.line_total, stmt.adjustment_total, stmt.total_amount) == (
        "DRAFT",
        119334,
        0,
        119334,
    )
    assert stmt.payout_due_date == date(2025, 11, 10)
    got = [
        (li.paid_amount, li.refund_amount_total, li.commission, li.payout_amount)
        for li in lines(factory, stmt.id)
    ]
    assert got == [(100000, 0, 10500, 89500), (33333, 0, 3499, 29834), (50000, 50000, 0, 0)]
    assert lines(factory, stmt.id)[0].source_transaction_id == r1.id


def test_statements_are_per_accommodation_host_and_month(tx, generate, factory) -> None:
    tx(accommodation_id=11, host_id=21)
    tx(accommodation_id=11, host_id=22)  # 소유가 바뀐 숙소: 호스트별로 나뉨(FR14.1, ADR-011)
    tx(accommodation_id=12, host_id=21)
    tx(accommodation_id=11, host_id=21, check_out=date(2025, 11, 1))  # 다른 달
    generate()
    with factory() as session:
        keys = sorted(
            session.execute(
                select(SettlementStatement.accommodation_id, SettlementStatement.host_id)
            ).all()
        )
    assert keys == [(11, 21), (11, 22), (12, 21)]


def test_kst_month_boundary_by_check_out_date(tx, generate, statement, factory) -> None:
    tx(check_out=date(2025, 10, 31))
    tx(check_out=date(2025, 11, 1))
    tx(check_out=date(2025, 10, 1))
    generate(OCT)
    assert len(lines(factory, statement().id)) == 2


def test_generating_twice_is_idempotent(tx, generate, statement, factory) -> None:
    tx()
    tx()
    generate()
    first = statement()
    again = generate()
    assert (again.created, again.refreshed) == (0, 0)
    second = statement()
    assert second.version == first.version
    assert len(lines(factory, first.id)) == 2  # FR14.5 예시: 같은 예약은 한 번만


def test_regeneration_picks_up_new_refund_and_transaction(
    tx, refund, generate, statement, factory
) -> None:
    first_tx = tx()
    generate()
    before = statement()
    refund(first_tx, 30000)
    tx(50000)
    result = generate()
    assert result.refreshed == 1
    after = statement()
    assert after.version == before.version + 1
    assert after.total_amount == 63000 + 45000
    with factory() as session:
        histories = list(session.scalars(select(StatementStatusHistory.cause)))
    assert histories == ["CREATED"]


def test_operation_start_month_lower_bound(tx, factory, session_factory) -> None:
    tx(check_out=date(2025, 9, 30))
    tx(check_out=date(2025, 11, 2))
    with factory() as session:
        started = StatementSettings(operation_started_at=datetime(2025, 10, 31, 15, tzinfo=UTC))
        assert lower_bound_month(session, started) == NOV
        assert lower_bound_month(session, StatementSettings()) == date(2025, 9, 1)
        pending = pending_months(session, started)
    assert pending[0] == NOV


def test_failure_isolates_one_statement_and_month_stays_running(
    tx, generate, factory, db_engine, caplog
) -> None:
    tx(accommodation_id=11)
    tx(accommodation_id=12)
    tx(accommodation_id=13)

    def fail_for_accommodation_12(conn, cursor, statement, parameters, context, executemany):  # noqa: ANN001
        if "INSERT INTO settlement_statement" in statement and isinstance(parameters, dict):
            if parameters.get("accommodation_id") == 12:
                from sqlalchemy.exc import OperationalError

                raise OperationalError(statement, parameters, Exception("injected"))

    caplog.set_level(logging.INFO, logger="settlement.statement")
    event.listen(db_engine, "before_cursor_execute", fail_for_accommodation_12)
    try:
        result = generate()
    finally:
        event.remove(db_engine, "before_cursor_execute", fail_for_accommodation_12)
    assert (result.created, result.failed, result.completed) == (2, 1, False)
    with factory() as session:
        assert session.get(StatementGenerationRun, OCT).status == "RUNNING"
    assert any(
        r.getMessage().startswith("statement.failed accommodation_id=12") for r in caplog.records
    )
    retry = generate()
    assert (retry.created, retry.failed, retry.completed) == (1, 0, True)
    with factory() as session:
        run = session.get(StatementGenerationRun, OCT)
        assert (run.status, run.attempts) == ("COMPLETED", 2)
    assert any(r.getMessage().startswith("statement.generation_retry") for r in caplog.records)


def test_generation_log_line(tx, generate, caplog) -> None:
    tx()
    caplog.set_level(logging.INFO, logger="settlement.statement")
    generate()
    line = next(
        r.getMessage()
        for r in caplog.records
        if r.getMessage().startswith("statement.generation month=")
    )
    assert line.startswith("statement.generation month=2025-10 created=1 refreshed=0 carryovers=0")
    assert "100000" not in line
