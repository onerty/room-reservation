"""이의 정합성 점검과 표 제약 (NFR4.4, BR3.2, NFR5.7). 실제 MySQL이 필요합니다.

위반 데이터는 서비스를 거치지 않고 직접 만듭니다(시험 데이터 준비용).
"""

from __future__ import annotations

from datetime import UTC, datetime

import pytest
from sqlalchemy import text, update
from sqlalchemy.exc import DBAPIError

from settlement.dispute.consistency import check_disputes
from settlement.dispute.models import SettlementDispute
from settlement.statement import service as statement_service

from .conftest import ADMIN

pytestmark = pytest.mark.db

NOW = datetime(2026, 11, 29, tzinfo=UTC)


def test_normal_flow_is_consistent(factory, confirmed, submit, decide) -> None:
    stmt = confirmed()
    decide(submit(stmt.id).id, "REJECT", None)
    decide(submit(stmt.id).id, "APPROVE", 3000)
    submit(stmt.id)
    with factory() as session:
        assert check_disputes(session) == []


@pytest.mark.allow_inconsistency
def test_approved_dispute_without_matching_adjustment(factory, confirmed, submit, decide) -> None:
    stmt = confirmed()
    approved = decide(submit(stmt.id).id, "APPROVE", 3000)
    with factory() as session, session.begin():
        session.execute(
            update(SettlementDispute)
            .where(SettlementDispute.id == approved.id)
            .values(adjustment_amount=4000)
        )
    with factory() as session:
        assert check_disputes(session) == [
            f"dispute {approved.id}: 조정 {approved.adjustment_id}와 금액·정산서가 다름"
        ]
    # 원인 ID가 다른 조정을 가리키면 "조정 0건"입니다.
    with factory() as session, session.begin():
        other = statement_service.add_adjustment(
            session,
            stmt.id,
            source_type="DISPUTE",
            source_id="x-1",
            amount=1,
            reason="r",
            actor=ADMIN,
        )
        session.execute(
            text("UPDATE settlement_adjustment SET source_id = 'x-2' WHERE id = :id"),
            {"id": approved.adjustment_id},
        )
        session.execute(
            update(SettlementDispute)
            .where(SettlementDispute.id == approved.id)
            .values(adjustment_id=other.id, adjustment_amount=1)
        )
    with factory() as session:
        assert check_disputes(session) == [f"dispute {approved.id}: DISPUTE 조정 0건"]


@pytest.mark.allow_inconsistency
def test_adjustment_pointing_at_rejected_dispute(factory, confirmed, submit, decide) -> None:
    stmt = confirmed()
    rejected = decide(submit(stmt.id).id, "REJECT", None)
    with factory() as session, session.begin():
        adjustment = statement_service.add_adjustment(
            session,
            stmt.id,
            source_type="DISPUTE",
            source_id=str(rejected.id),
            amount=100,
            reason="r",
            actor=ADMIN,
        )
    with factory() as session:
        assert check_disputes(session) == [
            f"adjustment {adjustment.id}: 이의 {rejected.id}가 REJECTED인데 조정이 있음"
        ]


@pytest.mark.allow_inconsistency
def test_two_open_disputes_on_one_statement(factory, confirmed, submit) -> None:
    stmt = confirmed()
    submit(stmt.id)
    with factory() as session, session.begin():
        session.add(
            SettlementDispute(
                statement_id=stmt.id, host_id=21, content="c", status="SUBMITTED", submitted_at=NOW
            )
        )
    with factory() as session:
        assert check_disputes(session) == [f"statement {stmt.id}: 열린 이의 2건"]


def test_check_constraint_rejects_bad_decision_fields(factory, confirmed) -> None:
    stmt = confirmed()
    bad = [
        {"status": "SUBMITTED", "decision_reason": "r"},
        {"status": "REJECTED"},
        {
            "status": "REJECTED",
            "decision_reason": "r",
            "decided_at": NOW,
            "decided_by": "a",
            "adjustment_amount": 1,
        },
        {"status": "APPROVED", "decision_reason": "r", "decided_at": NOW, "decided_by": "a"},
        {"status": "OPEN"},
    ]
    for values in bad:
        with factory() as session, pytest.raises(DBAPIError) as info:
            session.add(
                SettlementDispute(
                    statement_id=stmt.id, host_id=21, content="c", submitted_at=NOW, **values
                )
            )
            session.flush()
        assert info.value.orig.args[0] == 3819, values  # ER_CHECK_CONSTRAINT_VIOLATED


@pytest.mark.allow_inconsistency
def test_check_finds_bad_decision_fields_when_constraint_is_off(factory, confirmed) -> None:
    """DB 제약이 없던 데이터(복원 등)도 점검이 잡는지 봅니다. 시험 안에서만 제약을 잠시 끕니다."""
    stmt = confirmed()
    alter = "ALTER TABLE settlement_dispute ALTER CHECK ck_dispute_decision_fields {}"
    with factory() as session:
        session.execute(text(alter.format("NOT ENFORCED")))
    try:
        with factory() as session, session.begin():
            row = SettlementDispute(
                statement_id=stmt.id,
                host_id=21,
                content="c",
                status="REJECTED",
                decision_reason=None,
                submitted_at=NOW,
            )
            session.add(row)
        with factory() as session:
            assert check_disputes(session) == [f"dispute {row.id}: REJECTED 결정 필드 조합이 틀림"]
    finally:
        with factory() as session, session.begin():
            session.execute(text("DELETE FROM settlement_dispute"))
        with factory() as session:
            session.execute(text(alter.format("ENFORCED")))
