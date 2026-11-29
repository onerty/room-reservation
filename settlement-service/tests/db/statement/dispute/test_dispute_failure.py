"""승인의 원자성 (NFR7.72, BR2.4). 실제 MySQL이 필요합니다.

조정과 정산서 갱신이 끝난 뒤 이의 이력 저장에서 실패시켜, 모두 되돌아가는지 봅니다.
"""

from __future__ import annotations

import pytest
from sqlalchemy import func, select
from sqlalchemy.exc import OperationalError

from settlement.dispute import service
from settlement.dispute.models import DisputeStatusHistory, SettlementDispute
from settlement.statement.models import (
    SettlementAdjustment,
    SettlementStatement,
    StatementStatusHistory,
)

pytestmark = pytest.mark.db


def _fail(*_args, **_kwargs):
    raise OperationalError("INSERT dispute_status_history", {}, Exception("injected"))


def _counts(factory) -> tuple[int, int, int]:
    with factory() as session:
        return tuple(
            session.scalar(select(func.count()).select_from(model))
            for model in (SettlementAdjustment, StatementStatusHistory, DisputeStatusHistory)
        )


@pytest.mark.parametrize(("decision", "amount"), [("APPROVE", -100000), ("REJECT", None)])
def test_history_failure_rolls_back_everything(
    factory, confirmed, submit, decide, fresh, monkeypatch, decision, amount
) -> None:
    stmt = confirmed()
    dispute = submit(stmt.id)
    before = fresh(SettlementStatement, stmt.id)
    counts = _counts(factory)
    monkeypatch.setattr(service, "_history", _fail)
    with pytest.raises(OperationalError):
        decide(dispute.id, decision, amount)
    after = fresh(SettlementStatement, stmt.id)
    assert (after.status, after.total_amount, after.adjustment_total, after.version) == (
        before.status,
        before.total_amount,
        before.adjustment_total,
        before.version,
    )
    assert fresh(SettlementDispute, dispute.id).status == "SUBMITTED"
    assert _counts(factory) == counts


def test_submit_history_failure_leaves_no_dispute(factory, confirmed, submit, monkeypatch) -> None:
    stmt = confirmed()
    monkeypatch.setattr(service, "_history", _fail)
    with pytest.raises(OperationalError):
        submit(stmt.id)
    with factory() as session:
        assert session.scalar(select(func.count()).select_from(SettlementDispute)) == 0
