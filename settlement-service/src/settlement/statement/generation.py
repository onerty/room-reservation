"""월 초안 생성 (BR3, BR5.6, functional-spec 3.1절, reliability-design 1절).

작업 잠금을 쥔 상태에서 부릅니다. 정산서(묶음)마다 한 트랜잭션이고, 한 묶음의 실패는 그 묶음만 되돌립니다.
"""

from __future__ import annotations

import logging
import time
from dataclasses import dataclass
from datetime import date, datetime

from sqlalchemy import func, select
from sqlalchemy.orm import Session, sessionmaker

from settlement.db import db_utc_now
from settlement.source_ingestion.models import SourceTransaction
from settlement.statement import months
from settlement.statement.aggregate import (
    SYSTEM,
    Actor,
    attach,
    get_or_create_statement,
    refresh_draft,
)
from settlement.statement.jobs_lock import JobLock, LockLost
from settlement.statement.models import (
    DRAFT,
    OPEN_FOR_ADJUSTMENT,
    CarryoverAdjustment,
    SettlementStatement,
    StatementGenerationRun,
)
from settlement.statement.settings import StatementSettings

logger = logging.getLogger("settlement.statement")


@dataclass
class GenerationResult:
    target_month: date
    created: int = 0
    refreshed: int = 0
    carryovers: int = 0
    failed: int = 0
    seconds: float = 0.0
    completed: bool = False


def lower_bound_month(session: Session, settings: StatementSettings) -> date | None:
    """운영 시작 월. 없으면 원천 거래의 가장 이른 체크아웃 월(BR3.1)."""
    started = months.operation_start_month(settings.operation_started_at)
    if started is not None:
        return started
    earliest = session.scalar(select(func.min(SourceTransaction.check_out_date)))
    return months.month_start(earliest) if earliest is not None else None


class InvalidTargetMonth(ValueError):
    """끝나지 않은 달이나 운영 시작 전 달입니다(BR3.1)."""


def check_target_month(target_month: date, now: datetime, settings: StatementSettings) -> date:
    """끝난 달이면서 운영 시작 월 이후인 달만 받습니다. API와 명령줄이 같이 씁니다."""
    first = months.month_start(target_month)
    started = months.operation_start_month(settings.operation_started_at)
    if not months.is_completed(first, now) or (started is not None and first < started):
        raise InvalidTargetMonth("끝난 달이면서 운영 시작 월 이후인 달만 생성할 수 있습니다")
    return first


def run_completed(session: Session, target_month: date) -> bool:
    run = session.get(StatementGenerationRun, months.month_start(target_month))
    return run is not None and run.status == "COMPLETED"


def apply_carryovers(
    session: Session, statement: SettlementStatement, now: datetime, actor: Actor
) -> int:
    """원인 정산서 대상 월이 이 정산서보다 이른 PENDING 이월 대기 조정을 붙입니다(BR5.6)."""
    if statement.status not in OPEN_FOR_ADJUSTMENT:
        return 0
    pending = list(
        session.scalars(
            select(CarryoverAdjustment)
            .join(
                SettlementStatement,
                SettlementStatement.id == CarryoverAdjustment.origin_statement_id,
            )
            .where(
                CarryoverAdjustment.accommodation_id == statement.accommodation_id,
                CarryoverAdjustment.host_id == statement.host_id,
                CarryoverAdjustment.status == "PENDING",
                SettlementStatement.target_month < statement.target_month,
            )
            .order_by(CarryoverAdjustment.id)
            .with_for_update(of=CarryoverAdjustment)
        )
    )
    for carryover in pending:
        adjustment = attach(
            session,
            statement,
            adjustment_type="CARRYOVER",
            source_type=carryover.source_type,
            source_id=carryover.source_id,
            amount=carryover.amount,
            reason=carryover.reason,
            actor=actor,
            now=now,
            source_transaction_id=carryover.source_transaction_id,
            previous_payout=carryover.previous_payout_amount,
            recalculated_payout=carryover.recalculated_payout_amount,
            origin_statement_id=carryover.origin_statement_id,
        )
        carryover.status = "APPLIED"
        carryover.applied_statement_id = statement.id
        carryover.applied_adjustment_id = adjustment.id
        carryover.applied_at = now
    session.flush()
    return len(pending)


def build_group(
    session: Session, accommodation_id: int, host_id: int, target_month: date, actor: Actor
) -> tuple[bool, bool, int]:
    """한 묶음의 정산서를 만들거나 갱신합니다. (만듦, 갱신함, 붙인 이월 수)."""
    now = db_utc_now(session)
    statement, created = get_or_create_statement(
        session, accommodation_id, host_id, target_month, now, actor
    )
    refreshed = False
    if statement.status == DRAFT:
        refreshed = refresh_draft(session, statement, now) and not created
    carryovers = apply_carryovers(session, statement, now, actor)
    return created, refreshed, carryovers


def _groups(session: Session, target_month: date) -> list[tuple[int, int]]:
    first = months.month_start(target_month)
    from_transactions = session.execute(
        select(SourceTransaction.accommodation_id, SourceTransaction.host_id)
        .where(
            SourceTransaction.check_out_date >= first,
            SourceTransaction.check_out_date < months.next_month(first),
        )
        .distinct()
    ).all()
    from_carryovers = session.execute(
        select(CarryoverAdjustment.accommodation_id, CarryoverAdjustment.host_id)
        .join(
            SettlementStatement, SettlementStatement.id == CarryoverAdjustment.origin_statement_id
        )
        .where(CarryoverAdjustment.status == "PENDING", SettlementStatement.target_month < first)
        .distinct()
    ).all()
    return sorted({(int(a), int(h)) for a, h in [*from_transactions, *from_carryovers]})


def _start_run(factory: sessionmaker[Session], target_month: date, actor: Actor) -> int:
    with factory() as session, session.begin():
        now = db_utc_now(session)
        run = session.get(StatementGenerationRun, target_month, with_for_update=True)
        if run is None:
            run = StatementGenerationRun(
                target_month=target_month,
                status="RUNNING",
                started_at=now,
                statements_created=0,
                statements_refreshed=0,
                attempts=1,
                triggered_by=actor.id[:64],
            )
            session.add(run)
        else:
            run.status = "RUNNING"
            run.started_at = now
            run.completed_at = None
            run.attempts += 1
            run.triggered_by = actor.id[:64]
        return run.attempts


def generate_month(
    factory: sessionmaker[Session],
    lock: JobLock,
    target_month: date,
    actor: Actor = SYSTEM,
    global_warnings: int | None = None,
) -> GenerationResult:
    target_month = months.month_start(target_month)
    started = time.monotonic()
    result = GenerationResult(target_month=target_month)
    attempts = _start_run(factory, target_month, actor)
    if attempts > 1:
        logger.warning(
            "statement.generation_retry month=%s attempts=%s",
            months.format_month(target_month),
            attempts,
        )
    with factory() as session:
        groups = _groups(session, target_month)
    for accommodation_id, host_id in groups:
        lock.ensure()
        try:
            with factory() as session, session.begin():
                created, refreshed, carryovers = build_group(
                    session, accommodation_id, host_id, target_month, actor
                )
        except LockLost:
            raise
        except Exception as error:  # 묶음 하나만 되돌리고 계속합니다(NFR7.41).
            result.failed += 1
            logger.error(
                "statement.failed accommodation_id=%s host_id=%s stage=generation error=%s",
                accommodation_id,
                host_id,
                type(error).__name__,
            )
            continue
        result.created += int(created)
        result.refreshed += int(refreshed)
        result.carryovers += carryovers
    with factory() as session, session.begin():
        run = session.get(StatementGenerationRun, target_month, with_for_update=True)
        if run is not None:
            run.statements_created += result.created
            run.statements_refreshed += result.refreshed
            if result.failed == 0:
                run.status = "COMPLETED"
                run.completed_at = db_utc_now(session)
                result.completed = True
    result.seconds = time.monotonic() - started
    logger.info(
        "statement.generation month=%s created=%s refreshed=%s carryovers=%s global_warnings=%s failed=%s seconds=%.3f",
        months.format_month(target_month),
        result.created,
        result.refreshed,
        result.carryovers,
        "-" if global_warnings is None else global_warnings,
        result.failed,
        result.seconds,
    )
    return result
