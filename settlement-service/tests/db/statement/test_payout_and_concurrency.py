"""지급·회수 기록, 동시성, U11 함수, 정합성 점검 (BR6, BR10, FR19.2~FR19.5, NFR3.10~NFR3.13, NFR4).

실제 MySQL이 필요합니다.
"""

from __future__ import annotations

import threading
from datetime import date

import pytest
from sqlalchemy import select, text, update

from settlement.statement import consistency, service
from settlement.statement.generation import generate_month
from settlement.statement.jobs_lock import JobsBusy, statement_job_lock
from settlement.statement.models import (
    PayoutRecord,
    SettlementAdjustment,
    SettlementLineItem,
    SettlementStatement,
    StatementStatusHistory,
)

from .conftest import ADMIN, NOV, OCT

pytestmark = pytest.mark.db


def test_paid_record_from_payout_pending(factory, tx, generate, statement, confirm, pay) -> None:
    tx()
    generate()
    confirm(statement())
    record = pay(statement())
    assert (record.record_type, record.processed_amount, record.recorded_by) == (
        "PAID",
        90000,
        "admin-1",
    )
    assert statement().status == "PAID"
    with factory() as session:
        history = session.scalars(
            select(StatementStatusHistory).order_by(StatementStatusHistory.id.desc())
        ).first()
    assert (
        history.from_status,
        history.to_status,
        history.cause,
        history.total_amount_at_change,
    ) == (
        "PAYOUT_PENDING",
        "PAID",
        "PAID",
        90000,
    )


def test_recovered_only_from_recovery_pending(
    factory, tx, refund, generate, statement, confirm, pay, reflect
) -> None:
    october = tx()
    generate()
    confirm(statement())
    with pytest.raises(service.StatementError) as caught:
        pay(statement(), "RECOVERED")
    assert caught.value.code == "INVALID_STATUS"
    pay(statement())
    refund(october, 100000)
    reflect()
    generate(NOV)
    confirm(statement(month=NOV))
    record = pay(statement(month=NOV), "RECOVERED")
    assert (record.processed_amount, statement(month=NOV).status) == (-90000, "RECOVERED")


def test_draft_and_second_record_are_rejected(tx, generate, statement, confirm, pay) -> None:
    tx()
    generate()
    with pytest.raises(service.StatementError):
        pay(statement())
    confirm(statement())
    pay(statement())
    with pytest.raises(service.StatementError) as caught:
        pay(statement())
    assert caught.value.code == "INVALID_STATUS"


def test_same_version_confirmed_twice_only_once(factory, tx, generate, statement) -> None:
    tx()
    generate()
    stmt = statement()
    outcomes: list[str] = []
    barrier = threading.Barrier(2)

    def attempt() -> None:
        barrier.wait()
        try:
            with factory() as session, session.begin():
                service.confirm(
                    session,
                    stmt.id,
                    expected_version=stmt.version,
                    actor=ADMIN,
                    override_reason=None,
                    ingestion=None,
                )
            outcomes.append("ok")
        except service.StatementError as error:
            outcomes.append(error.code)

    threads = [threading.Thread(target=attempt) for _ in range(2)]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join()
    assert sorted(outcomes) == ["STATEMENT_VERSION_CONFLICT", "ok"]


def test_payout_first_then_refund_goes_to_next_statement(
    factory, tx, refund, generate, statement, confirm, reflect
) -> None:
    october = tx()
    generate()
    stmt = confirm(statement())
    # 지급 기록이 정산서를 잠근 동안 반영 작업이 기다렸다가, 바뀐 상태(PAID)로 다시 판단하는지 확인합니다.
    holder = factory()
    holder.begin()
    service.record_payout(
        holder, stmt.id, expected_version=stmt.version, record_type="PAID", memo=None, actor=ADMIN
    )
    refund(october, 100000)
    done = threading.Event()

    def run_reflection() -> None:
        reflect()
        done.set()

    worker = threading.Thread(target=run_reflection)
    worker.start()
    assert not done.wait(1.0)  # 행 잠금 때문에 기다림
    holder.commit()
    holder.close()
    worker.join(10)
    with factory() as session:
        adjustments = list(session.scalars(select(SettlementAdjustment)))
    assert adjustments == []  # PAID 정산서에는 붙지 않음 → 이월 대기
    assert statement().total_amount == 90000


def test_two_connections_generating_concurrently_do_not_duplicate(factory, tx, db_engine) -> None:
    for n in range(30):
        tx(accommodation_id=100 + n)
    results: list[object] = []

    def worker() -> None:
        try:
            with statement_job_lock(db_engine) as lock:
                results.append(generate_month(factory, lock, OCT))
        except JobsBusy:
            results.append("busy")

    threads = [threading.Thread(target=worker) for _ in range(2)]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join()
    with factory() as session:
        assert session.scalar(select(text("COUNT(*)")).select_from(SettlementStatement)) == 30
        assert session.scalar(select(text("COUNT(*)")).select_from(SettlementLineItem)) == 30


def test_lock_held_elsewhere_is_busy(db_engine) -> None:
    with statement_job_lock(db_engine), pytest.raises(JobsBusy), statement_job_lock(db_engine):
        pass


def test_dispute_adjustment_for_u11(factory, tx, generate, statement, confirm, pay) -> None:
    tx()
    generate()
    with factory() as session, session.begin(), pytest.raises(service.StatementError) as caught:
        service.add_adjustment(
            session,
            statement().id,
            source_type="DISPUTE",
            source_id="9",
            amount=-1,
            reason="x",
            actor=ADMIN,
        )
    assert caught.value.code == "INVALID_STATUS"  # 초안에는 붙이지 않음
    stmt = confirm(statement())
    with factory() as session, session.begin():
        first = service.add_adjustment(
            session,
            stmt.id,
            source_type="DISPUTE",
            source_id="9",
            amount=-5000,
            reason="이의 승인",
            actor=ADMIN,
        )
    with factory() as session, session.begin():
        again = service.add_adjustment(
            session,
            stmt.id,
            source_type="DISPUTE",
            source_id="9",
            amount=-5000,
            reason="이의 승인",
            actor=ADMIN,
        )
    assert first.id == again.id
    with factory() as session:
        state = service.get_statement_state(session, stmt.id)
    assert (state.total_amount, state.status) == (85000, "PAYOUT_PENDING")
    pay(statement())
    with factory() as session, session.begin(), pytest.raises(service.StatementAlreadyProcessed):
        service.add_adjustment(
            session,
            stmt.id,
            source_type="DISPUTE",
            source_id="10",
            amount=-1,
            reason="x",
            actor=ADMIN,
        )
    with pytest.raises(ValueError):
        with factory() as session, session.begin():
            service.add_adjustment(
                session,
                stmt.id,
                source_type="REFUND",
                source_id="1",
                amount=-1,
                reason="x",
                actor=ADMIN,
            )
    with factory() as session:
        assert service.get_statement_state(session, 999999) is None
        assert session.scalar(select(PayoutRecord.processed_amount)) == 85000


@pytest.mark.allow_inconsistency
def test_consistency_checks_catch_tampering(
    factory, tx, refund, generate, statement, confirm
) -> None:
    t = tx()
    refund(t, 10000)
    generate()
    stmt = confirm(statement())
    with factory() as session, session.begin():
        session.execute(
            update(SettlementStatement)
            .where(SettlementStatement.id == stmt.id)
            .values(line_total=1, total_amount=1)
        )
        session.execute(text("SET FOREIGN_KEY_CHECKS = 0"))
        session.execute(
            update(SettlementLineItem)
            .where(SettlementLineItem.statement_id == stmt.id)
            .values(refund_amount_total=20000, commission=8000, payout_amount=72000)
        )
        session.execute(text("SET FOREIGN_KEY_CHECKS = 1"))
    with factory() as session:
        fields = {problem["field"] for problem in consistency.check_statements(session)}
        assert {"lineTotal", "ledger"} <= fields
        assert any(name.endswith("refundAmountTotal") for name in fields)
        assert consistency.recompute_confirmed(session) == []  # 항목 계산 자체는 입력과 맞음
        session.execute(
            text(
                "INSERT INTO settlement_adjustment (statement_id, adjustment_type, source_type, source_id, "
                "source_transaction_id, amount, previous_payout_amount, recalculated_payout_amount, reason, "
                "created_at, created_by) VALUES (:s, 'LATE_TRANSACTION', 'TRANSACTION', :t, :t, 0, 0, 0, 'x', "
                "NOW(6), 'test')"
            ),
            {"s": stmt.id, "t": str(t.id)},
        )
        session.commit()
        violations = consistency.integrity_violations(session)
    checks = {item["check"] for item in violations}
    assert checks == {"transaction_payout_mismatch", "late_transaction_with_line_item"}


def test_reflection_failure_is_isolated(
    factory, tx, refund, generate, statement, confirm, reflect, db_engine
) -> None:
    a = tx(accommodation_id=11)
    b = tx(accommodation_id=12)
    generate()
    confirm(statement(accommodation_id=11))
    confirm(statement(accommodation_id=12))
    refund(a, 1000)
    refund(b, 1000)
    from sqlalchemy import event
    from sqlalchemy.exc import OperationalError

    target = statement(accommodation_id=12).id

    def fail(conn, cursor, statement_sql, parameters, context, executemany):  # noqa: ANN001
        if statement_sql.startswith("INSERT INTO settlement_adjustment") and isinstance(
            parameters, dict
        ):
            if parameters.get("statement_id") == target:
                raise OperationalError(statement_sql, parameters, Exception("injected"))

    event.listen(db_engine, "before_cursor_execute", fail)
    try:
        result = reflect()
    finally:
        event.remove(db_engine, "before_cursor_execute", fail)
    assert (result.refund_adjustments, result.failed) == (1, 1)
    retry = reflect()
    assert (retry.refund_adjustments, retry.failed) == (1, 0)
    assert date(2025, 10, 1) == statement(accommodation_id=12).target_month
