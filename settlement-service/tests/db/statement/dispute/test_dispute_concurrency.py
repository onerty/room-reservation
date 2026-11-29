"""이의 동시성 (NFR3.23~NFR3.25, BR2.3, BR2.5, BR3.1). 실제 MySQL이 필요합니다.

한 세션이 트랜잭션을 연 채 잠금을 쥐고, 다른 스레드의 요청이 기다리는지 본 뒤 커밋해 순서를 고정합니다.
"""

from __future__ import annotations

import threading
from collections.abc import Callable

import pytest
from sqlalchemy import func, select

from settlement.dispute import service
from settlement.dispute.models import SettlementDispute
from settlement.statement import service as statement_service
from settlement.statement.models import SettlementAdjustment, SettlementStatement
from settlement.statement.service import StatementError

from .conftest import ADMIN, HOST_ID

pytestmark = pytest.mark.db


def _blocked_until_commit(factory, hold: Callable, attempt: Callable) -> str:
    """`hold`를 연 트랜잭션에서 실행하고, `attempt`가 잠금을 기다리는지 확인한 뒤 커밋합니다."""
    holder = factory()
    holder.begin()
    hold(holder)
    outcome: list[str] = []
    done = threading.Event()

    def run() -> None:
        try:
            with factory() as session, session.begin():
                attempt(session)
            outcome.append("ok")
        except StatementError as error:
            outcome.append(error.code)
        except Exception as error:  # noqa: BLE001  교착 등 예상 밖 오류도 결과로 확인합니다.
            outcome.append(type(error).__name__)
        done.set()

    worker = threading.Thread(target=run)
    worker.start()
    try:
        assert not done.wait(1.0)  # 행 잠금 때문에 기다림
    finally:
        holder.commit()
        holder.close()
    worker.join(15)
    assert done.is_set()
    return outcome[0]


def _approve(dispute_id: int, amount: int = 5000) -> Callable:
    return lambda session: service.decide(
        session, dispute_id, decision="APPROVE", reason="r", amount=amount, actor=ADMIN
    )


def _reject(dispute_id: int) -> Callable:
    return lambda session: service.decide(
        session, dispute_id, decision="REJECT", reason="r", amount=None, actor=ADMIN
    )


def _adjustments(factory) -> int:
    with factory() as session:
        return session.scalar(select(func.count()).select_from(SettlementAdjustment))


@pytest.mark.parametrize("second", ["approve", "reject"])
def test_two_decisions_on_one_dispute(factory, confirmed, submit, fresh, second) -> None:
    stmt = confirmed()
    dispute = submit(stmt.id)
    later = _approve(dispute.id, 9000) if second == "approve" else _reject(dispute.id)
    assert _blocked_until_commit(factory, _approve(dispute.id), later) == "DISPUTE_ALREADY_DECIDED"
    assert _adjustments(factory) == 1
    assert fresh(SettlementStatement, stmt.id).total_amount == 95000
    assert fresh(SettlementDispute, dispute.id).adjustment_amount == 5000


def test_payout_first_then_approval_is_refused(factory, confirmed, submit, fresh) -> None:
    stmt = confirmed()
    dispute = submit(stmt.id)

    def pay(session) -> None:
        statement_service.record_payout(
            session,
            stmt.id,
            expected_version=stmt.version,
            record_type="PAID",
            memo=None,
            actor=ADMIN,
        )

    assert _blocked_until_commit(factory, pay, _approve(dispute.id)) == (
        "STATEMENT_ALREADY_PROCESSED"
    )
    assert fresh(SettlementDispute, dispute.id).status == "SUBMITTED"
    assert _adjustments(factory) == 0
    assert fresh(SettlementStatement, stmt.id).total_amount == 90000


def test_approval_first_then_payout_with_old_version_conflicts(
    factory, confirmed, submit, fresh
) -> None:
    stmt = confirmed()
    dispute = submit(stmt.id)

    def pay(session) -> None:
        statement_service.record_payout(
            session,
            stmt.id,
            expected_version=stmt.version,
            record_type="PAID",
            memo=None,
            actor=ADMIN,
        )

    assert _blocked_until_commit(factory, _approve(dispute.id), pay) == "STATEMENT_VERSION_CONFLICT"
    after = fresh(SettlementStatement, stmt.id)
    assert (after.status, after.total_amount) == ("PAYOUT_PENDING", 95000)


def test_two_submissions_at_once(factory, confirmed) -> None:
    stmt = confirmed()
    barrier = threading.Barrier(2)
    outcomes: list[str] = []

    def attempt() -> None:
        barrier.wait()
        try:
            with factory() as session, session.begin():
                service.submit(session, stmt.id, HOST_ID, "내용")
            outcomes.append("ok")
        except StatementError as error:
            outcomes.append(error.code)
        except Exception as error:  # noqa: BLE001  교착(1213)이면 이름으로 드러납니다.
            outcomes.append(type(error).__name__)

    threads = [threading.Thread(target=attempt) for _ in range(2)]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join(15)
    assert sorted(outcomes) == ["DISPUTE_ALREADY_OPEN", "ok"]


def test_submission_waits_for_approval_on_same_statement(factory, confirmed, submit) -> None:
    stmt = confirmed()
    dispute = submit(stmt.id)
    # 승인이 이의 → 정산서를 잠근 동안 새 이의 제기는 정산서 잠금을 기다리고, 승인 뒤에는 받아들여집니다.
    outcome = _blocked_until_commit(
        factory,
        _approve(dispute.id),
        lambda session: service.submit(session, stmt.id, HOST_ID, "또 있습니다"),
    )
    assert outcome == "ok"
