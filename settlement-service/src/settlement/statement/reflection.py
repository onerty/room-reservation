"""확정 후 반영 작업 (BR5, functional-spec 3.3절, reliability-design 4절).

미반영 원천 환불과 미반영 대상 거래를 "반영 기록 없음" 조건으로 찾아, 원인 정산서(체크아웃 월)별로 처리합니다.
- 원인 정산서 DRAFT: 초안 갱신
- 원인 정산서 없음, 그 달 생성 완료: 초안 생성
- 원인 정산서 처리 전: 그 정산서에 환불·늦은 거래 조정
- 원인 정산서 처리 완료: 다음 처리 전 정산서에 이월 조정, 없으면 이월 대기
"""

from __future__ import annotations

import logging
import time
from dataclasses import dataclass
from datetime import date, datetime

from sqlalchemy import String, cast, exists, func, select
from sqlalchemy.orm import Session, sessionmaker

from settlement.db import db_utc_now
from settlement.source_ingestion.models import SourceRefund, SourceTransaction
from settlement.statement import calculation, consistency, months
from settlement.statement.aggregate import (
    SYSTEM,
    Actor,
    adjustment_key,
    attach,
    group_transactions,
    is_reflected,
    lock_statement,
    next_open_statement_ids,
    reflect_refunds,
    reflected_payout,
    reflected_refund_total,
    reflections_by_refund,
    refresh_draft,
    refunds_by_transaction,
)
from settlement.statement.generation import (
    apply_carryovers,
    build_group,
    lower_bound_month,
    run_completed,
)
from settlement.statement.jobs_lock import JobLock, LockLost
from settlement.statement.models import (
    DRAFT,
    OPEN_FOR_ADJUSTMENT,
    CarryoverAdjustment,
    RefundReflection,
    SettlementAdjustment,
    SettlementLineItem,
    SettlementStatement,
)
from settlement.statement.settings import StatementSettings

logger = logging.getLogger("settlement.statement")
MAX_ATTEMPTS = 3

Key = tuple[int, int, date]


@dataclass
class ReflectionResult:
    refund_adjustments: int = 0
    late_adjustments: int = 0
    carryovers: int = 0
    drafts_refreshed: int = 0
    drafts_created: int = 0
    failed: int = 0
    integrity_violations: int = 0
    seconds: float = 0.0


@dataclass
class _Counts:
    refunds: int = 0
    late: int = 0
    carryovers: int = 0
    refreshed: int = 0
    created: int = 0


def _key(accommodation_id: int, host_id: int, check_out: date) -> Key:
    return (int(accommodation_id), int(host_id), months.month_start(check_out))


def candidate_keys(session: Session, lower: date) -> list[Key]:
    """반영 기록 없는 원천 환불·대상 거래의 (숙소, 호스트, 체크아웃 월)."""
    unreflected_refunds = session.execute(
        select(
            SourceTransaction.accommodation_id,
            SourceTransaction.host_id,
            SourceTransaction.check_out_date,
        )
        .join(SourceRefund, SourceRefund.source_transaction_id == SourceTransaction.id)
        .outerjoin(RefundReflection, RefundReflection.source_refund_id == SourceRefund.id)
        .where(
            RefundReflection.source_refund_id.is_(None), SourceTransaction.check_out_date >= lower
        )
        .distinct()
    ).all()
    tx_key = cast(SourceTransaction.id, String)
    unlined = session.execute(
        select(
            SourceTransaction.accommodation_id,
            SourceTransaction.host_id,
            SourceTransaction.check_out_date,
        )
        .outerjoin(
            SettlementLineItem, SettlementLineItem.source_transaction_id == SourceTransaction.id
        )
        .where(
            SettlementLineItem.id.is_(None),
            SourceTransaction.check_out_date >= lower,
            ~exists().where(
                SettlementAdjustment.source_type == "TRANSACTION",
                SettlementAdjustment.source_id == tx_key,
            ),
            ~exists().where(
                CarryoverAdjustment.source_type == "TRANSACTION",
                CarryoverAdjustment.source_id == tx_key,
            ),
        )
        .distinct()
    ).all()
    return sorted({_key(*row) for row in [*unreflected_refunds, *unlined]})


def _statement_by_key(session: Session, key: Key) -> SettlementStatement | None:
    accommodation_id, host_id, month = key
    return session.scalars(
        select(SettlementStatement)
        .where(
            SettlementStatement.accommodation_id == accommodation_id,
            SettlementStatement.host_id == host_id,
            SettlementStatement.target_month == month,
        )
        .execution_options(populate_existing=True)
    ).first()


def _place(
    session: Session,
    origin: SettlementStatement,
    target: SettlementStatement | None,
    *,
    kind: str,
    source_type: str,
    source_id: str,
    transaction: SourceTransaction,
    previous: int,
    recalculated: int,
    reason: str,
    actor: Actor,
    now: datetime,
    counts: _Counts,
) -> None:
    amount = recalculated - previous
    common = {
        "source_type": source_type,
        "source_id": source_id,
        "amount": amount,
        "actor": actor,
        "now": now,
        "source_transaction_id": transaction.id,
        "previous_payout": previous,
        "recalculated_payout": recalculated,
    }
    if target is not None and target.id == origin.id:
        attach(session, origin, adjustment_type=kind, reason=reason, **common)
        return
    carry_reason = f"{reason} / 처리 완료 정산서 #{origin.id}에서 이월"
    counts.carryovers += 1
    if target is not None:
        attach(
            session,
            target,
            adjustment_type="CARRYOVER",
            reason=carry_reason,
            origin_statement_id=origin.id,
            **common,
        )
        return
    session.add(
        CarryoverAdjustment(
            accommodation_id=origin.accommodation_id,
            host_id=origin.host_id,
            source_type=source_type,
            source_id=source_id,
            source_transaction_id=transaction.id,
            amount=amount,
            previous_payout_amount=previous,
            recalculated_payout_amount=recalculated,
            origin_statement_id=origin.id,
            reason=carry_reason[:500],
            status="PENDING",
            created_at=now,
        )
    )
    session.flush()


def _apply_confirmed(
    session: Session,
    origin: SettlementStatement,
    target: SettlementStatement | None,
    actor: Actor,
    now: datetime,
    counts: _Counts,
) -> None:
    transactions = group_transactions(
        session, origin.accommodation_id, origin.host_id, origin.target_month
    )
    lined = set(
        session.scalars(
            select(SettlementLineItem.source_transaction_id).where(
                SettlementLineItem.statement_id == origin.id
            )
        )
    )
    refunds = refunds_by_transaction(session, [tx.id for tx in transactions])
    reflections = reflections_by_refund(
        session, [r.id for items in refunds.values() for r in items]
    )
    for transaction in transactions:
        unreflected = [r for r in refunds[transaction.id] if r.id not in reflections]
        late_id = str(transaction.id)
        if transaction.id not in lined and not is_reflected(session, "TRANSACTION", late_id):
            refunded = int(transaction.backfilled_refund_amount) + sum(
                r.refund_amount for r in unreflected
            )
            recalculated = calculation.payout(
                transaction.amount, refunded, transaction.commission_rate_basis_points
            )
            _place(
                session,
                origin,
                target,
                kind="LATE_TRANSACTION",
                source_type="TRANSACTION",
                source_id=late_id,
                transaction=transaction,
                previous=0,
                recalculated=recalculated,
                reason=f"확정 후 늦게 발견된 거래(원천 거래 {transaction.id})",
                actor=actor,
                now=now,
                counts=counts,
            )
            reflect_refunds(session, unreflected, adjustment_key("TRANSACTION", late_id), now)
            counts.late += 1
            continue
        for refund in unreflected:
            refund_key = str(refund.refund_id)
            if not is_reflected(session, "REFUND", refund_key):
                previous = reflected_payout(session, transaction)
                refunded = reflected_refund_total(session, transaction) + refund.refund_amount
                recalculated = calculation.payout(
                    transaction.amount, refunded, transaction.commission_rate_basis_points
                )
                _place(
                    session,
                    origin,
                    target,
                    kind="REFUND",
                    source_type="REFUND",
                    source_id=refund_key,
                    transaction=transaction,
                    previous=previous,
                    recalculated=recalculated,
                    reason=f"확정 후 환불(환불 기록 {refund.refund_id})",
                    actor=actor,
                    now=now,
                    counts=counts,
                )
                counts.refunds += 1
            reflect_refunds(session, [refund], adjustment_key("REFUND", refund_key), now)


def process_key(factory: sessionmaker[Session], key: Key, actor: Actor = SYSTEM) -> _Counts:
    """원인 정산서 하나를 처리합니다. 잠근 뒤 상태가 바뀌었으면 처음부터 다시 판단합니다."""
    counts = _Counts()
    accommodation_id, host_id, month = key
    for _attempt in range(MAX_ATTEMPTS):
        with factory() as session:
            with session.begin():
                now = db_utc_now(session)
                origin = _statement_by_key(session, key)
                if origin is None:
                    if not run_completed(session, month):
                        return counts
                    created, refreshed, carried = build_group(
                        session, accommodation_id, host_id, month, actor
                    )
                    counts.created += int(created)
                    counts.refreshed += int(refreshed)
                    counts.carryovers += carried
                    return counts
                seen = origin.status
                if seen in OPEN_FOR_ADJUSTMENT:
                    locked = lock_statement(session, origin.id)
                    if locked is None or locked.status != seen:
                        session.rollback()
                        continue
                    if locked.status == DRAFT:
                        if refresh_draft(session, locked, now):
                            counts.refreshed += 1
                        counts.carryovers += apply_carryovers(session, locked, now, actor)
                        return counts
                    _apply_confirmed(session, locked, locked, actor, now, counts)
                    return counts
                # 처리 완료(끝 상태)인 원인 정산서는 잠그지 않고, 붙일 정산서 하나만 잠급니다.
                candidates = next_open_statement_ids(session, accommodation_id, host_id, month)
                target = lock_statement(session, candidates[0]) if candidates else None
                if target is not None and target.status not in OPEN_FOR_ADJUSTMENT:
                    session.rollback()
                    continue
                _apply_confirmed(session, origin, target, actor, now, counts)
                return counts
    raise RuntimeError("정산서 상태가 계속 바뀌어 반영하지 못했습니다")


def overdue_drafts(session: Session, now: datetime) -> int:
    return int(
        session.scalar(
            select(func.count())
            .select_from(SettlementStatement)
            .where(
                SettlementStatement.status == DRAFT,
                SettlementStatement.payout_due_date <= months.kst_date(now),
            )
        )
        or 0
    )


def run_reflection(
    factory: sessionmaker[Session],
    lock: JobLock,
    settings: StatementSettings,
    actor: Actor = SYSTEM,
) -> ReflectionResult:
    started = time.monotonic()
    result = ReflectionResult()
    with factory() as session:
        lower = lower_bound_month(session, settings)
        keys = candidate_keys(session, lower) if lower is not None else []
    for key in keys:
        lock.ensure()
        try:
            counts = process_key(factory, key, actor)
        except LockLost:
            raise
        except Exception as error:  # 정산서 하나만 되돌리고 계속합니다(NFR7.41).
            result.failed += 1
            logger.error(
                "statement.failed accommodation_id=%s host_id=%s month=%s stage=reflection error=%s",
                key[0],
                key[1],
                months.format_month(key[2]),
                type(error).__name__,
            )
            continue
        result.refund_adjustments += counts.refunds
        result.late_adjustments += counts.late
        result.carryovers += counts.carryovers
        result.drafts_refreshed += counts.refreshed
        result.drafts_created += counts.created
    with factory() as session:
        violations = consistency.integrity_violations(session)
        result.integrity_violations = sum(item["count"] for item in violations)
        for item in violations:
            logger.error(
                "statement.integrity_violation check=%s count=%s", item["check"], item["count"]
            )
        overdue = overdue_drafts(session, db_utc_now(session))
    if overdue:
        logger.warning("statement.overdue drafts=%s", overdue)
    result.seconds = time.monotonic() - started
    logger.info(
        "statement.reflection refund_adjustments=%s late_adjustments=%s carryovers=%s "
        "drafts_refreshed=%s drafts_created=%s failed=%s seconds=%.3f",
        result.refund_adjustments,
        result.late_adjustments,
        result.carryovers,
        result.drafts_refreshed,
        result.drafts_created,
        result.failed,
        result.seconds,
    )
    return result
