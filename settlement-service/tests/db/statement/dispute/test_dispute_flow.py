"""이의 제기·결정 흐름 (FR21.1~FR21.4, BR1, BR2, NFR7.73, NFR6.35). 실제 MySQL이 필요합니다."""

from __future__ import annotations

import pytest
from sqlalchemy import func, select

from settlement.dispute import service
from settlement.dispute.models import DisputeStatusHistory, SettlementDispute
from settlement.statement.models import (
    SettlementAdjustment,
    SettlementLineItem,
    SettlementStatement,
    StatementStatusHistory,
)

from .conftest import HOST_ID

pytestmark = pytest.mark.db


def _history(factory, dispute_id: int) -> list[tuple]:
    with factory() as session:
        return [
            (h.from_status, h.to_status, h.actor_type, h.actor_id, h.reason)
            for h in session.scalars(
                select(DisputeStatusHistory)
                .where(DisputeStatusHistory.dispute_id == dispute_id)
                .order_by(DisputeStatusHistory.id)
            )
        ]


def _count(factory, model) -> int:
    with factory() as session:
        return session.scalar(select(func.count()).select_from(model))


def test_submit_creates_dispute_and_history(factory, confirmed, submit) -> None:
    stmt = confirmed()
    dispute = submit(stmt.id, "  환불 1건이 빠졌습니다  ")
    assert (dispute.status, dispute.statement_id, dispute.host_id) == (
        "SUBMITTED",
        stmt.id,
        HOST_ID,
    )
    assert dispute.content == "  환불 1건이 빠졌습니다  "  # 원문 그대로
    assert dispute.submitted_at.tzinfo is not None
    assert _history(factory, dispute.id) == [(None, "SUBMITTED", "HOST", str(HOST_ID), None)]


def test_positive_approval_raises_total_and_keeps_line_items(
    factory, confirmed, submit, decide, fresh
) -> None:
    stmt = confirmed()
    with factory() as session:
        lines_before = [
            (line.id, line.payout_amount) for line in session.scalars(select(SettlementLineItem))
        ]
    approved = decide(submit(stmt.id).id, "APPROVE", 7000, "누락분 지급")
    after = fresh(SettlementStatement, stmt.id)
    assert (after.status, after.total_amount, after.adjustment_total) == (
        "PAYOUT_PENDING",
        97000,
        7000,
    )
    assert after.version == stmt.version + 1
    adjustment = fresh(SettlementAdjustment, approved.adjustment_id)
    assert (
        adjustment.adjustment_type,
        adjustment.source_type,
        adjustment.source_id,
        adjustment.amount,
        adjustment.reason,
        adjustment.created_by,
    ) == ("DISPUTE", "DISPUTE", str(approved.id), 7000, "누락분 지급", "admin-1")
    with factory() as session:
        assert [
            (line.id, line.payout_amount) for line in session.scalars(select(SettlementLineItem))
        ] == lines_before
    assert (approved.status, approved.adjustment_amount, approved.decision_reason) == (
        "APPROVED",
        7000,
        "누락분 지급",
    )
    assert _history(factory, approved.id)[-1] == (
        "SUBMITTED",
        "APPROVED",
        "ADMIN",
        "admin-1",
        "누락분 지급",
    )


def test_negative_approval_moves_to_recovery_pending(
    factory, confirmed, submit, decide, fresh
) -> None:
    stmt = confirmed()
    decide(submit(stmt.id).id, "APPROVE", -100000)
    after = fresh(SettlementStatement, stmt.id)
    assert (after.status, after.total_amount) == ("RECOVERY_PENDING", -10000)
    with factory() as session:
        last = session.scalars(
            select(StatementStatusHistory).order_by(StatementStatusHistory.id.desc())
        ).first()
    assert (last.from_status, last.to_status, last.cause) == (
        "PAYOUT_PENDING",
        "RECOVERY_PENDING",
        "ADJUSTED",
    )


def test_reject_leaves_statement_unchanged(factory, confirmed, submit, decide, fresh) -> None:
    stmt = confirmed()
    rejected = decide(submit(stmt.id).id, "REJECT", None, "근거가 없습니다")
    after = fresh(SettlementStatement, stmt.id)
    assert (after.total_amount, after.version, after.status) == (90000, stmt.version, stmt.status)
    assert (rejected.status, rejected.adjustment_id, rejected.adjustment_amount) == (
        "REJECTED",
        None,
        None,
    )
    assert rejected.decided_by == "admin-1" and rejected.decided_at is not None
    assert _count(factory, SettlementAdjustment) == 0


def test_submit_refusals(factory, confirmed, submit, decide, pay, statement, generate, tx) -> None:
    stmt = confirmed()
    first = submit(stmt.id)
    with pytest.raises(service.DisputeRefused) as caught:
        submit(stmt.id)
    assert (caught.value.status, caught.value.code) == (409, "DISPUTE_ALREADY_OPEN")
    decide(first.id, "REJECT", None)
    second = submit(stmt.id)  # 결정된 뒤에는 다시 낼 수 있음
    decide(second.id, "REJECT", None)
    pay(stmt)
    with pytest.raises(service.DisputeRefused) as caught:
        submit(stmt.id)
    assert (caught.value.status, caught.value.code) == (409, "DISPUTE_NOT_ALLOWED")
    for statement_id, host_id in ((stmt.id, 99), (999_999, HOST_ID)):
        with pytest.raises(service.DisputeRefused) as caught:
            submit(statement_id, host_id=host_id)
        assert (caught.value.status, caught.value.code) == (404, "NOT_FOUND")
    tx(accommodation_id=12)
    generate()
    draft = statement(accommodation_id=12)
    with pytest.raises(service.DisputeRefused) as caught:
        submit(draft.id)
    assert caught.value.status == 404
    assert _count(factory, SettlementDispute) == 2


def test_decided_dispute_cannot_be_decided_again(factory, confirmed, submit, decide) -> None:
    stmt = confirmed()
    approved = decide(submit(stmt.id).id, "APPROVE", 1000)
    for decision, amount in (("APPROVE", 1000), ("REJECT", None)):
        with pytest.raises(service.DisputeRefused) as caught:
            decide(approved.id, decision, amount)
        assert (caught.value.status, caught.value.code) == (409, "DISPUTE_ALREADY_DECIDED")
    with pytest.raises(service.DisputeRefused) as caught:
        decide(999_999)
    assert (caught.value.status, caught.value.code) == (404, "NOT_FOUND")
    assert _count(factory, SettlementAdjustment) == 1


def test_approval_after_payout_is_refused_and_reject_still_works(
    factory, confirmed, submit, decide, pay, fresh
) -> None:
    stmt = confirmed()
    dispute = submit(stmt.id)
    pay(stmt)
    paid = fresh(SettlementStatement, stmt.id)
    with pytest.raises(service.DisputeRefused) as caught:
        decide(dispute.id, "APPROVE", 5000)
    assert (caught.value.status, caught.value.code) == (409, "STATEMENT_ALREADY_PROCESSED")
    assert fresh(SettlementDispute, dispute.id).status == "SUBMITTED"
    assert _count(factory, SettlementAdjustment) == 0
    assert fresh(SettlementStatement, stmt.id).version == paid.version
    assert decide(dispute.id, "REJECT", None).status == "REJECTED"
    assert fresh(SettlementStatement, stmt.id).version == paid.version


def test_service_guards_reject_bad_arguments(confirmed, submit, decide) -> None:
    dispute = submit(confirmed().id)
    for decision, amount in (("MAYBE", 1), ("APPROVE", None), ("APPROVE", 0), ("REJECT", 5)):
        with pytest.raises(ValueError):
            decide(dispute.id, decision, amount)


def test_list_filters_and_orders(factory, confirmed, submit, decide) -> None:
    first = confirmed()
    second = confirmed(accommodation_id=12)
    a = submit(first.id)
    decide(a.id, "REJECT", None)
    b = submit(first.id)
    c = submit(second.id)
    with factory() as session:
        everything = service.list_disputes(session)
        assert [row.dispute.id for row in everything] == [a.id, b.id, c.id]
        assert everything[2].accommodation_id == 12
        assert everything[0].statement_status == "PAYOUT_PENDING"
        open_ = service.list_disputes(session, status="SUBMITTED")
        assert [row.dispute.id for row in open_] == [b.id, c.id]
        mine = service.list_disputes(session, statement_id=first.id)
        assert [row.dispute.id for row in mine] == [a.id, b.id]
        page = service.list_disputes(session, limit=1, offset=1)
        assert [row.dispute.id for row in page] == [b.id]
