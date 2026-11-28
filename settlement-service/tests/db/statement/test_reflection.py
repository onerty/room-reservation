"""확정 후 반영: 환불 조정, 늦은 거래, 이월 (BR5, FR18, FR19.1, 사람 결정 Q2, NFR4.3, NFR7.40).

실제 MySQL이 필요합니다.
"""

from __future__ import annotations

import logging
from datetime import date

import pytest
from sqlalchemy import select

from settlement.statement import service
from settlement.statement.models import (
    CarryoverAdjustment,
    SettlementAdjustment,
    StatementStatusHistory,
)

from .conftest import ADMIN, DEC, NOV

pytestmark = pytest.mark.db


def adjustments(factory, statement_id=None):
    with factory() as session:
        query = select(SettlementAdjustment).order_by(SettlementAdjustment.id)
        if statement_id is not None:
            query = query.where(SettlementAdjustment.statement_id == statement_id)
        return [
            (
                a.adjustment_type,
                a.source_type,
                a.amount,
                a.previous_payout_amount,
                a.recalculated_payout_amount,
            )
            for a in session.scalars(query)
        ]


def carryovers(factory):
    with factory() as session:
        return [
            (c.status, c.amount, c.previous_payout_amount)
            for c in session.scalars(select(CarryoverAdjustment).order_by(CarryoverAdjustment.id))
        ]


@pytest.fixture
def confirmed_october(tx, generate, statement, confirm):
    t = tx(100000)  # 10%: 지급 90,000
    generate()
    confirm(statement())
    return t


def test_refund_after_confirm_adjusts_same_unprocessed_statement(
    factory, confirmed_october, refund, reflect, statement
) -> None:
    refund(confirmed_october, 30000)
    refund(confirmed_october, 20000)
    result = reflect()
    assert result.refund_adjustments == 2
    stmt = statement()
    # FR18.3 확장 시나리오: 63,000 − 90,000 = −27,000, 45,000 − 63,000 = −18,000
    assert adjustments(factory, stmt.id) == [
        ("REFUND", "REFUND", -27000, 90000, 63000),
        ("REFUND", "REFUND", -18000, 63000, 45000),
    ]
    assert (stmt.status, stmt.total_amount) == ("PAYOUT_PENDING", 45000)


def test_same_refund_twice_makes_one_adjustment(
    factory, confirmed_october, refund, reflect
) -> None:
    refund(confirmed_october, 100000)
    reflect()
    again = reflect()
    assert again.refund_adjustments == 0
    assert len(adjustments(factory)) == 1


def test_full_refund_after_paid_goes_to_next_month_as_carryover(
    factory, confirmed_october, refund, reflect, statement, pay, tx, generate
) -> None:
    pay(statement())
    tx(50000, check_out=date(2025, 11, 3))
    generate(NOV)  # 11월 초안이 있으면 그 초안에 바로 붙음
    refund(confirmed_october, 100000)
    result = reflect()
    assert result.carryovers == 1
    november = statement(month=NOV)
    assert adjustments(factory, november.id) == [("CARRYOVER", "REFUND", -90000, 90000, 0)]
    assert november.total_amount == 45000 - 90000


def test_pending_carryover_and_consecutive_partial_refunds(
    factory, confirmed_october, refund, reflect, statement, pay, generate
) -> None:
    # 리뷰 1차 Major: 이월 대기 중 두 번째 부분 환불은 −18,000이어야 함(−45,000이 아님)
    pay(statement())
    refund(confirmed_october, 30000)
    reflect()
    refund(confirmed_october, 20000)
    reflect()
    assert carryovers(factory) == [("PENDING", -27000, 90000), ("PENDING", -18000, 63000)]
    generate(NOV)
    november = statement(month=NOV)
    assert november.total_amount == -45000
    assert carryovers(factory) == [("APPLIED", -27000, 90000), ("APPLIED", -18000, 63000)]


def test_carryover_skips_processed_statements(
    factory, confirmed_october, refund, reflect, statement, pay, tx, generate, confirm
) -> None:
    pay(statement())
    tx(50000, check_out=date(2025, 11, 3))
    generate(NOV)
    confirm(statement(month=NOV))
    pay(statement(month=NOV))
    tx(70000, check_out=date(2025, 12, 3))
    generate(DEC)
    refund(confirmed_october, 100000)
    reflect()
    assert adjustments(factory, statement(month=DEC).id) == [
        ("CARRYOVER", "REFUND", -90000, 90000, 0)
    ]


def test_fr19_1_sign_transitions(factory, tx, generate, statement, confirm) -> None:
    tx(55556)  # 10%: 지급 50,001 → 아래 조정으로 정확히 0을 만들기 위해 이의 조정 사용
    generate()
    stmt = confirm(statement())
    with factory() as session, session.begin():
        service.add_adjustment(
            session,
            stmt.id,
            source_type="DISPUTE",
            source_id="d-1",
            amount=-stmt.total_amount,
            reason="이의 승인",
            actor=ADMIN,
        )
    assert statement().status == "NO_ACTION_REQUIRED"
    with factory() as session, session.begin():
        service.add_adjustment(
            session,
            stmt.id,
            source_type="DISPUTE",
            source_id="d-2",
            amount=-10000,
            reason="이의 승인",
            actor=ADMIN,
        )
    assert statement().status == "RECOVERY_PENDING"
    with factory() as session:
        causes = [
            (h.from_status, h.to_status, h.cause)
            for h in session.scalars(
                select(StatementStatusHistory).order_by(StatementStatusHistory.id)
            )
        ]
    assert causes[-2:] == [
        ("PAYOUT_PENDING", "NO_ACTION_REQUIRED", "ADJUSTED"),
        ("NO_ACTION_REQUIRED", "RECOVERY_PENDING", "ADJUSTED"),
    ]


def test_late_transaction_on_unprocessed_statement(
    factory, confirmed_october, tx, refund, reflect, statement
) -> None:
    late = tx(20000)  # 확정 뒤 체크아웃 10월 거래가 늦게 나타남(Q2)
    refund(late, 5000)
    result = reflect()
    assert result.late_adjustments == 1
    stmt = statement()
    assert adjustments(factory, stmt.id) == [("LATE_TRANSACTION", "TRANSACTION", 13500, 0, 13500)]
    refund(late, 5000)
    reflect()
    assert adjustments(factory, stmt.id)[-1] == ("REFUND", "REFUND", -4500, 13500, 9000)
    assert statement().total_amount == 90000 + 13500 - 4500  # 합계 = 90,000 + 9,000


def test_late_transaction_after_paid_is_carried_and_later_refund_uses_its_baseline(
    factory, confirmed_october, tx, refund, reflect, statement, pay, generate
) -> None:
    pay(statement())
    late = tx(20000)
    reflect()
    assert carryovers(factory) == [("PENDING", 18000, 0)]
    refund(late, 20000)
    reflect()
    assert carryovers(factory)[-1] == ("PENDING", -18000, 18000)
    generate(NOV)
    assert statement(month=NOV).total_amount == 0


def test_backfilled_refund_is_part_of_cumulative_refund(
    factory, tx, refund, generate, statement, confirm, reflect
) -> None:
    t = tx(100000, backfilled=30000, origin="BACKFILL")  # 지급 63,000
    generate()
    confirm(statement())
    refund(t, 20000)
    reflect()
    assert adjustments(factory) == [("REFUND", "REFUND", -18000, 63000, 45000)]


def test_refunds_for_months_without_generation_are_left_alone(factory, tx, refund, reflect) -> None:
    t = tx(check_out=date(2025, 12, 5))
    refund(t, 1000)
    result = reflect()
    assert (result.refund_adjustments, result.drafts_created, result.drafts_refreshed) == (0, 0, 0)
    assert adjustments(factory) == []


def test_new_group_in_completed_month_gets_a_draft(
    factory, tx, generate, reflect, statement
) -> None:
    tx(accommodation_id=11)
    generate()
    tx(accommodation_id=12)  # 생성 뒤 처음 나타난 묶음
    result = reflect()
    assert result.drafts_created == 1
    assert statement(accommodation_id=12).status == "DRAFT"


def test_reflection_refreshes_drafts(factory, tx, refund, generate, reflect, statement) -> None:
    t = tx()
    generate()
    refund(t, 10000)
    result = reflect()
    assert result.drafts_refreshed == 1
    assert statement().total_amount == 81000


def test_reflection_log_line(confirmed_october, refund, reflect, caplog) -> None:
    refund(confirmed_october, 1000)
    caplog.set_level(logging.INFO, logger="settlement.statement")
    reflect()
    line = next(
        r.getMessage() for r in caplog.records if r.getMessage().startswith("statement.reflection ")
    )
    assert line.startswith(
        "statement.reflection refund_adjustments=1 late_adjustments=0 carryovers=0"
    )
    assert (
        any(r.getMessage().startswith("statement.overdue drafts=") for r in caplog.records) is False
    )


def test_overdue_draft_warning(tx, generate, reflect, caplog) -> None:
    tx()
    generate()  # 2025-10 초안, 지급 예정일 2025-11-10은 지났음(Q3)
    caplog.set_level(logging.INFO, logger="settlement.statement")
    reflect()
    assert any(r.getMessage() == "statement.overdue drafts=1" for r in caplog.records)
