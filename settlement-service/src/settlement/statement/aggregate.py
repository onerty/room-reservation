"""정산서 한 건의 트랜잭션 안 작업 (ADR-007, ADR-014, scalability-design 2·4절).

- 바꾸는 트랜잭션은 READ COMMITTED 세션에서 실행하고, 첫 SQL로 정산서 행을 잠급니다.
- 판단에 쓰는 값은 모두 잠금 뒤에 읽습니다(`populate_existing`).
- 한 트랜잭션은 정산서 행을 하나만 잠급니다.
"""

from __future__ import annotations

from collections.abc import Iterable, Sequence
from dataclasses import dataclass
from datetime import date, datetime
from typing import Any

from sqlalchemy import func, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session, sessionmaker

from settlement.source_ingestion.models import SourceRefund, SourceTransaction
from settlement.statement import calculation, months
from settlement.statement.models import (
    DRAFT,
    UNPROCESSED,
    CarryoverAdjustment,
    RefundReflection,
    SettlementAdjustment,
    SettlementLineItem,
    SettlementStatement,
    StatementStatusHistory,
)

CHUNK = 500


@dataclass(frozen=True)
class Actor:
    type: str
    id: str


SYSTEM = Actor("SYSTEM", "system")


def statement_session_factory(factory: sessionmaker[Session]) -> sessionmaker[Session]:
    """같은 엔진을 READ COMMITTED로 쓰는 세션 팩토리(scalability-design 4절)."""
    engine = factory.kw["bind"]
    return sessionmaker(
        bind=engine.execution_options(isolation_level="READ COMMITTED"), expire_on_commit=False
    )


def _chunks(values: Sequence[int]) -> Iterable[Sequence[int]]:
    for start in range(0, len(values), CHUNK):
        yield values[start : start + CHUNK]


# ---------- 잠금과 생성 ----------


def lock_statement(session: Session, statement_id: int) -> SettlementStatement | None:
    return session.scalars(
        select(SettlementStatement)
        .where(SettlementStatement.id == statement_id)
        .with_for_update()
        .execution_options(populate_existing=True)
    ).first()


def lock_statement_by_key(
    session: Session, accommodation_id: int, host_id: int, target_month: date
) -> SettlementStatement | None:
    return session.scalars(
        select(SettlementStatement)
        .where(
            SettlementStatement.accommodation_id == accommodation_id,
            SettlementStatement.host_id == host_id,
            SettlementStatement.target_month == target_month,
        )
        .with_for_update()
        .execution_options(populate_existing=True)
    ).first()


def get_or_create_statement(
    session: Session,
    accommodation_id: int,
    host_id: int,
    target_month: date,
    now: datetime,
    actor: Actor,
) -> tuple[SettlementStatement, bool]:
    """잠근 정산서와 새로 만들었는지. 유일 키 경합이면 저장점을 되돌리고 다시 잠가 읽습니다."""
    found = lock_statement_by_key(session, accommodation_id, host_id, target_month)
    if found is not None:
        return found, False
    statement = SettlementStatement(
        accommodation_id=accommodation_id,
        host_id=host_id,
        target_month=target_month,
        status=DRAFT,
        line_total=0,
        adjustment_total=0,
        total_amount=0,
        payout_due_date=months.payout_due_date(target_month),
        version=1,
        created_at=now,
        updated_at=now,
    )
    savepoint = session.begin_nested()
    try:
        session.add(statement)
        session.flush()
    except IntegrityError:
        savepoint.rollback()
        found = lock_statement_by_key(session, accommodation_id, host_id, target_month)
        if found is None:
            raise
        return found, False
    savepoint.commit()
    add_history(session, statement, None, DRAFT, actor, "CREATED", now)
    return statement, True


def add_history(
    session: Session,
    statement: SettlementStatement,
    from_status: str | None,
    to_status: str,
    actor: Actor,
    cause: str,
    now: datetime,
    reason: str | None = None,
    warnings: Any | None = None,
) -> None:
    session.add(
        StatementStatusHistory(
            statement_id=statement.id,
            from_status=from_status,
            to_status=to_status,
            total_amount_at_change=statement.total_amount,
            actor_type=actor.type,
            actor_id=actor.id[:64],
            cause=cause,
            reason=reason[:500] if reason else None,
            warnings=warnings,
            changed_at=now,
        )
    )


def bump(statement: SettlementStatement, now: datetime) -> None:
    statement.version += 1
    statement.updated_at = now


def recompute_totals(session: Session, statement: SettlementStatement) -> bool:
    """항목·조정 합으로 합계를 다시 계산합니다(BR2.3). 바뀌었으면 True."""
    session.flush()
    line_total = session.scalar(
        select(func.coalesce(func.sum(SettlementLineItem.payout_amount), 0)).where(
            SettlementLineItem.statement_id == statement.id
        )
    )
    adjustment_total = session.scalar(
        select(func.coalesce(func.sum(SettlementAdjustment.amount), 0)).where(
            SettlementAdjustment.statement_id == statement.id
        )
    )
    line_total, adjustment_total = int(line_total or 0), int(adjustment_total or 0)
    total = line_total + adjustment_total
    changed = (statement.line_total, statement.adjustment_total, statement.total_amount) != (
        line_total,
        adjustment_total,
        total,
    )
    statement.line_total, statement.adjustment_total, statement.total_amount = (
        line_total,
        adjustment_total,
        total,
    )
    return changed


# ---------- 원천 읽기 ----------


def group_transactions(
    session: Session, accommodation_id: int, host_id: int, target_month: date
) -> list[SourceTransaction]:
    first = months.month_start(target_month)
    return list(
        session.scalars(
            select(SourceTransaction)
            .where(
                SourceTransaction.accommodation_id == accommodation_id,
                SourceTransaction.host_id == host_id,
                SourceTransaction.check_out_date >= first,
                SourceTransaction.check_out_date < months.next_month(first),
            )
            .order_by(SourceTransaction.id)
        )
    )


def refunds_by_transaction(
    session: Session, transaction_ids: Sequence[int]
) -> dict[int, list[SourceRefund]]:
    result: dict[int, list[SourceRefund]] = {tx_id: [] for tx_id in transaction_ids}
    for chunk in _chunks(list(transaction_ids)):
        for refund in session.scalars(
            select(SourceRefund)
            .where(SourceRefund.source_transaction_id.in_(chunk))
            .order_by(SourceRefund.id)
        ):
            result[refund.source_transaction_id].append(refund)
    return result


def reflections_by_refund(
    session: Session, refund_ids: Sequence[int]
) -> dict[int, RefundReflection]:
    result: dict[int, RefundReflection] = {}
    for chunk in _chunks(list(refund_ids)):
        for reflection in session.scalars(
            select(RefundReflection).where(RefundReflection.source_refund_id.in_(chunk))
        ):
            result[reflection.source_refund_id] = reflection
    return result


def reflected_refund_total(session: Session, transaction: SourceTransaction) -> int:
    """초기 반영 합산 + 반영 기록된 원천 환불 합(누적 환불)."""
    reflected = session.scalar(
        select(func.coalesce(func.sum(SourceRefund.refund_amount), 0))
        .join(RefundReflection, RefundReflection.source_refund_id == SourceRefund.id)
        .where(RefundReflection.source_transaction_id == transaction.id)
    )
    return int(transaction.backfilled_refund_amount) + int(reflected or 0)


def reflected_payout(session: Session, transaction: SourceTransaction) -> int:
    """직전까지 반영된 그 거래의 지급액(BR5.2).

    항목·늦은 거래 조정·환불 조정(이월 대기 포함)은 모두 "그때까지 반영 기록된 환불"로 계산되므로,
    가장 최근 반영 결과(recalculatedPayoutAmount)는 반영 기록된 누적 환불로 다시 계산한 지급액과 같습니다.
    """
    return calculation.payout(
        transaction.amount,
        reflected_refund_total(session, transaction),
        transaction.commission_rate_basis_points,
    )


# ---------- 초안 갱신 (BR3.2) ----------


def _line_values(transaction: SourceTransaction, refunded: int) -> dict[str, int]:
    bp = transaction.commission_rate_basis_points
    return {
        "refund_amount_total": refunded,
        "backfilled_refund_amount": int(transaction.backfilled_refund_amount),
        "commission": calculation.commission(transaction.amount, refunded, bp),
        "payout_amount": calculation.payout(transaction.amount, refunded, bp),
    }


def refresh_draft(session: Session, statement: SettlementStatement, now: datetime) -> bool:
    """잠근 DRAFT 정산서를 원천 쪽과 맞춥니다. 항목은 추가·갱신만 합니다. 바뀌었으면 True."""
    if statement.status != DRAFT:
        raise ValueError("DRAFT 정산서만 갱신합니다")
    transactions = group_transactions(
        session, statement.accommodation_id, statement.host_id, statement.target_month
    )
    lines = {
        line.source_transaction_id: line
        for line in session.scalars(
            select(SettlementLineItem)
            .where(SettlementLineItem.statement_id == statement.id)
            .execution_options(populate_existing=True)
        )
    }
    refunds = refunds_by_transaction(session, [tx.id for tx in transactions])
    reflections = reflections_by_refund(
        session, [refund.id for items in refunds.values() for refund in items]
    )
    changed = False
    for transaction in transactions:
        line = lines.get(transaction.id)
        if line is None:
            line = SettlementLineItem(
                statement_id=statement.id,
                source_transaction_id=transaction.id,
                reservation_id=transaction.reservation_id,
                payment_id=transaction.payment_id,
                check_out_date=transaction.check_out_date,
                paid_amount=transaction.amount,
                applied_rate_basis_points=transaction.commission_rate_basis_points,
                applied_rate_version_id=transaction.commission_rate_version_id,
                created_at=now,
                updated_at=now,
                **_line_values(transaction, int(transaction.backfilled_refund_amount)),
            )
            session.add(line)
            session.flush()
            changed = True
        refunded = int(transaction.backfilled_refund_amount)
        for refund in refunds[transaction.id]:
            reflection = reflections.get(refund.id)
            if reflection is None:
                session.add(
                    RefundReflection(
                        source_refund_id=refund.id,
                        refund_id=refund.refund_id,
                        source_transaction_id=transaction.id,
                        line_item_id=line.id,
                        reflected_at=now,
                    )
                )
                changed = True
                refunded += refund.refund_amount
            elif reflection.line_item_id == line.id:
                refunded += refund.refund_amount
        values = _line_values(transaction, refunded)
        if any(getattr(line, key) != value for key, value in values.items()):
            for key, value in values.items():
                setattr(line, key, value)
            line.updated_at = now
            changed = True
    if recompute_totals(session, statement):
        changed = True
    if changed:
        bump(statement, now)
    return changed


def stale_reasons(session: Session, statement: SettlementStatement) -> list[str]:
    """확정 전 최신 확인(BR4.2): 항목 없는 대상 거래, 반영 기록 없는 원천 환불."""
    transactions = group_transactions(
        session, statement.accommodation_id, statement.host_id, statement.target_month
    )
    if not transactions:
        return []
    lined = set(
        session.scalars(
            select(SettlementLineItem.source_transaction_id).where(
                SettlementLineItem.statement_id == statement.id
            )
        )
    )
    reasons: list[str] = []
    if any(tx.id not in lined for tx in transactions):
        reasons.append("UNLINED_TRANSACTION")
    refunds = refunds_by_transaction(session, [tx.id for tx in transactions])
    refund_ids = [refund.id for items in refunds.values() for refund in items]
    reflections = reflections_by_refund(session, refund_ids)
    if any(refund_id not in reflections for refund_id in refund_ids):
        reasons.append("UNREFLECTED_REFUND")
    return reasons


# ---------- 조정 (BR5, BR6.1) ----------


def adjustment_key(source_type: str, source_id: str) -> str:
    return f"{source_type}:{source_id}"


def existing_adjustment(
    session: Session, source_type: str, source_id: str
) -> SettlementAdjustment | None:
    return session.scalars(
        select(SettlementAdjustment).where(
            SettlementAdjustment.source_type == source_type,
            SettlementAdjustment.source_id == source_id,
        )
    ).first()


def existing_carryover(
    session: Session, source_type: str, source_id: str
) -> CarryoverAdjustment | None:
    return session.scalars(
        select(CarryoverAdjustment).where(
            CarryoverAdjustment.source_type == source_type,
            CarryoverAdjustment.source_id == source_id,
        )
    ).first()


def is_reflected(session: Session, source_type: str, source_id: str) -> bool:
    return (
        existing_adjustment(session, source_type, source_id) is not None
        or existing_carryover(session, source_type, source_id) is not None
    )


def attach(
    session: Session,
    target: SettlementStatement,
    *,
    adjustment_type: str,
    source_type: str,
    source_id: str,
    amount: int,
    reason: str,
    actor: Actor,
    now: datetime,
    source_transaction_id: int | None = None,
    previous_payout: int | None = None,
    recalculated_payout: int | None = None,
    origin_statement_id: int | None = None,
) -> SettlementAdjustment:
    """잠근 정산서에 조정을 붙이고 합계·부호 상태·이력·version을 갱신합니다."""
    adjustment = SettlementAdjustment(
        statement_id=target.id,
        adjustment_type=adjustment_type,
        source_type=source_type,
        source_id=source_id,
        source_transaction_id=source_transaction_id,
        amount=amount,
        previous_payout_amount=previous_payout,
        recalculated_payout_amount=recalculated_payout,
        origin_statement_id=origin_statement_id,
        reason=reason[:500],
        created_at=now,
        created_by=actor.id[:64],
    )
    session.add(adjustment)
    session.flush()
    recompute_totals(session, target)
    if target.status in UNPROCESSED:
        new_status = calculation.status_for(target.total_amount)
        if new_status != target.status:
            previous = target.status
            target.status = new_status
            add_history(
                session,
                target,
                previous,
                new_status,
                actor,
                "ADJUSTED",
                now,
                reason=adjustment_key(source_type, source_id),
            )
    bump(target, now)
    return adjustment


def reflect_refunds(
    session: Session, refunds: Iterable[SourceRefund], key: str, now: datetime
) -> None:
    for refund in refunds:
        session.add(
            RefundReflection(
                source_refund_id=refund.id,
                refund_id=refund.refund_id,
                source_transaction_id=refund.source_transaction_id,
                adjustment_key=key,
                reflected_at=now,
            )
        )
    session.flush()


def next_open_statement_ids(
    session: Session, accommodation_id: int, host_id: int, after_month: date
) -> list[int]:
    """같은 (숙소, 호스트)에서 대상 월이 더 늦은 처리 전·초안 정산서 ID(이른 달부터, BR5.4)."""
    return list(
        session.scalars(
            select(SettlementStatement.id)
            .where(
                SettlementStatement.accommodation_id == accommodation_id,
                SettlementStatement.host_id == host_id,
                SettlementStatement.target_month > after_month,
                SettlementStatement.status.in_((DRAFT, *UNPROCESSED)),
            )
            .order_by(SettlementStatement.target_month)
        )
    )
