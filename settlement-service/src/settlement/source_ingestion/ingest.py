"""수집 실행 한 번 (rules.md BR1, BR3.4, BR3.5, reliability-design 1·2절).

순서: 잠금 대기 5초 설정 → 이름 잠금 → (잠금 뒤 첫 일반 읽기로 스냅샷) → 미해결 빈틈 재조회 →
새 범위 읽기 → 새 빈틈 기록 → 대기 초과 빈틈 만료 → 보류 재시도 → 확정 위치 갱신 → 커밋.
실행 하나가 트랜잭션 하나이고, 사건마다 저장점을 둡니다.
"""

from __future__ import annotations

import json
import logging
import time
from collections.abc import Callable
from dataclasses import dataclass, field
from datetime import timedelta

from sqlalchemy import func, select, text, update
from sqlalchemy.exc import DataError, IntegrityError, OperationalError
from sqlalchemy.orm import Session, sessionmaker

from settlement.db import acquire_lock, db_utc_now
from settlement.source_ingestion import handlers
from settlement.source_ingestion.handlers import Context, Outcome
from settlement.source_ingestion.models import (
    INGESTION_LOCK,
    IngestionState,
    OutboxGap,
    ProcessedEvent,
    QuarantinedEvent,
)
from settlement.source_ingestion.settings import IngestionSettings
from settlement.source_ingestion.source import OutboxRow, SourceReader

logger = logging.getLogger("settlement.source_ingestion")

LOCK_WAIT_SECONDS = 5
UNEXPECTED_ERROR_LIMIT = 5
MYSQL_LOCK_WAIT_TIMEOUT = 1205


class IngestionAborted(RuntimeError):
    """실행을 멈추고 전체를 롤백합니다(차단 규칙, 중단 신호)."""


class LockBusy(RuntimeError):
    """수집 잠금을 5초 안에 얻지 못했습니다."""


@dataclass
class RunResult:
    read: int = 0
    applied: int = 0
    duplicate: int = 0
    ignored: int = 0
    quarantined: int = 0
    held: int = 0
    unexpected: int = 0
    new_gaps: int = 0
    pending_gaps: int = 0
    expired_gaps: int = 0
    open_malformed: int = 0
    open_conflict: int = 0
    committed: int = 0
    scanned: int = 0
    elapsed_ms: int = 0
    skipped: str | None = None
    outcomes: dict[str, str] = field(default_factory=dict)


def _lock_code(error: OperationalError) -> int | None:
    args = getattr(error.orig, "args", ())
    return args[0] if args else None


def acquire_ingestion_lock(session: Session) -> None:
    """이름 잠금을 5초 대기로 잡습니다. 잠금 대기 설정은 잡은 직후(또는 실패 직후) 되돌립니다.

    되돌리기가 실패하면 그 연결을 무효화해 풀에 돌려보내지 않습니다(scalability-design 1절).
    """
    session.execute(text(f"SET SESSION innodb_lock_wait_timeout = {LOCK_WAIT_SECONDS}"))
    try:
        acquire_lock(session, INGESTION_LOCK)
    except OperationalError as error:
        if _lock_code(error) == MYSQL_LOCK_WAIT_TIMEOUT:
            raise LockBusy() from None
        raise
    finally:
        try:
            session.execute(text("SET SESSION innodb_lock_wait_timeout = DEFAULT"))
        except Exception:
            session.connection().invalidate()
            raise


def record(session: Session, row: OutboxRow, outcome: Outcome, now: object) -> None:
    """처리 기록과(격리·보류이면) 격리 행을 남깁니다."""
    stored = {
        handlers.APPLIED: "APPLIED",
        handlers.DUPLICATE: "DUPLICATE",
        handlers.IGNORED: "IGNORED",
        handlers.QUARANTINE: "QUARANTINED",
        handlers.HELD: "HELD",
    }[outcome.status]
    session.add(
        ProcessedEvent(
            event_id=row.event_id,
            sequence=row.sequence,
            event_type=row.event_type[:50],
            aggregate_type=row.aggregate_type[:30],
            aggregate_id=row.aggregate_id,
            occurred_at=row.occurred_at,
            outcome=stored,
            processed_at=now,
        )
    )
    if outcome.status in (handlers.QUARANTINE, handlers.HELD):
        add_quarantine(session, row, outcome, now)
    session.flush()


def add_quarantine(
    session: Session, row: OutboxRow, outcome: Outcome, now: object, detail: str | None = None
) -> None:
    session.add(
        QuarantinedEvent(
            event_id=row.event_id,
            sequence=row.sequence,
            event_type=row.event_type[:50],
            reservation_id=outcome.reservation_id,
            kind=outcome.kind or handlers.MALFORMED,
            reason_code=(outcome.reason or "UNKNOWN")[:50],
            detail=(detail if detail is not None else outcome.detail),
            payload=json.loads(row.payload_text),
            status="OPEN",
            created_at=now,
        )
    )


def _count(result: RunResult, outcome: Outcome) -> None:
    if outcome.status == handlers.APPLIED:
        result.applied += 1
    elif outcome.status == handlers.DUPLICATE:
        result.duplicate += 1
    elif outcome.status == handlers.IGNORED:
        result.ignored += 1
    elif outcome.status == handlers.QUARANTINE:
        result.quarantined += 1
    elif outcome.status == handlers.HELD:
        result.held += 1


def process_row(ctx: Context, row: OutboxRow, result: RunResult) -> None:
    """사건 하나를 저장점 안에서 처리합니다. 이미 처리한 사건은 건너뜁니다(BR2.1)."""
    session = ctx.session
    if session.get(ProcessedEvent, row.event_id) is not None:
        return
    savepoint = session.begin_nested()
    try:
        outcome = handlers.handle(ctx, row)
        record(session, row, outcome, ctx.now)
        savepoint.commit()
    except (DataError, IntegrityError) as error:
        # 사건 값 때문에 난 저장 오류만 그 사건을 격리합니다(BR3.5). 그 밖의 오류는 실행 전체를 롤백합니다.
        savepoint.rollback()
        result.unexpected += 1
        if result.unexpected > UNEXPECTED_ERROR_LIMIT:
            raise IngestionAborted("unexpected_error_limit") from None
        outcome = Outcome(
            handlers.QUARANTINE,
            handlers.MALFORMED,
            "UNEXPECTED_ERROR",
            type(getattr(error, "orig", error)).__name__,
            handlers.raw_reservation_id(row.payload_text),
        )
        with session.begin_nested():
            record(session, row, outcome, ctx.now)
    _count(result, outcome)
    result.outcomes[row.event_id] = outcome.status


def held_row(session: Session, held: QuarantinedEvent) -> OutboxRow | None:
    processed = session.get(ProcessedEvent, held.event_id)
    if processed is None:
        return None
    return OutboxRow(
        sequence=held.sequence,
        event_id=held.event_id,
        event_type=held.event_type,
        schema_version=1,
        aggregate_type=processed.aggregate_type,
        aggregate_id=processed.aggregate_id,
        occurred_at=processed.occurred_at,
        payload_text=json.dumps(held.payload),
    )


def retry_held(
    ctx: Context, held: QuarantinedEvent, result: RunResult | None = None
) -> Outcome | None:
    """보류 사건 하나를 다시 처리합니다(BR3.4)."""
    session = ctx.session
    row = held_row(session, held)
    if row is None:
        return None
    savepoint = session.begin_nested()
    try:
        outcome = handlers.handle(ctx, row)
    except (DataError, IntegrityError) as error:
        # 처음 처리(process_row)와 같이 저장 오류는 그 사건만 격리합니다(BR3.5). 실행을 막지 않습니다.
        savepoint.rollback()
        outcome = Outcome(
            handlers.QUARANTINE,
            handlers.MALFORMED,
            "UNEXPECTED_ERROR",
            type(getattr(error, "orig", error)).__name__,
            held.reservation_id,
        )
        savepoint = session.begin_nested()
    with savepoint:
        if outcome.status == handlers.HELD:
            return outcome
        processed = session.get(ProcessedEvent, held.event_id)
        if processed is None:  # held_row에서 확인함
            raise RuntimeError("처리 기록이 없습니다")
        held.status = "RESOLVED"
        held.resolved_at = ctx.now
        held.resolved_by = "system"
        if outcome.status == handlers.QUARANTINE:
            held.resolution_reason = f"became {outcome.kind}:{outcome.reason}"[:500]
            session.flush()
            add_quarantine(session, row, outcome, ctx.now, detail=f"held_reason={held.reason_code}")
            processed.outcome = "QUARANTINED"
        else:
            held.resolution_reason = f"applied:{outcome.status}"
            processed.outcome = "APPLIED" if outcome.status == handlers.APPLIED else outcome.status
        session.flush()
    if result is not None:
        _count(result, outcome)
    return outcome


def retry_held_for(ctx: Context, reservation_id: int | None = None) -> None:
    query = select(QuarantinedEvent).where(
        QuarantinedEvent.status == "OPEN", QuarantinedEvent.kind == handlers.HELD
    )
    if reservation_id is not None:
        query = query.where(QuarantinedEvent.reservation_id == reservation_id)
    for held in ctx.session.scalars(query.order_by(QuarantinedEvent.sequence)).all():
        retry_held(ctx, held)


def _advance_committed(session: Session, state: IngestionState) -> None:
    position = state.committed_position
    scanned = state.scanned_position
    if position >= scanned:
        return
    processed = set(
        session.scalars(
            select(ProcessedEvent.sequence).where(
                ProcessedEvent.sequence > position, ProcessedEvent.sequence <= scanned
            )
        )
    )
    closed = set(
        session.scalars(
            select(OutboxGap.sequence).where(
                OutboxGap.sequence > position,
                OutboxGap.sequence <= scanned,
                OutboxGap.status.in_(("EXPIRED", "RESOLVED")),
            )
        )
    )
    while position < scanned and (position + 1 in processed or position + 1 in closed):
        position += 1
    state.committed_position = position


def _tally(session: Session, result: RunResult, state: IngestionState) -> None:
    gaps = session.execute(
        select(OutboxGap.status, func.count())
        .where(OutboxGap.status.in_(("PENDING", "EXPIRED")))
        .group_by(OutboxGap.status)
    ).all()
    counts = {status: int(count) for status, count in gaps}
    result.pending_gaps = counts.get("PENDING", 0)
    result.expired_gaps = counts.get("EXPIRED", 0)
    kinds = session.execute(
        select(QuarantinedEvent.kind, func.count())
        .where(QuarantinedEvent.status == "OPEN")
        .group_by(QuarantinedEvent.kind)
    ).all()
    open_counts = {kind: int(count) for kind, count in kinds}
    result.open_malformed = open_counts.get(handlers.MALFORMED, 0)
    result.open_conflict = open_counts.get(handlers.CONFLICT, 0)
    result.committed = state.committed_position
    result.scanned = state.scanned_position


def run_once(
    session_factory: sessionmaker[Session],
    settings: IngestionSettings,
    should_stop: Callable[[], bool] = lambda: False,
) -> RunResult:
    """수집을 한 번 실행합니다. 잠금 경합이면 건너뛰고, 실패하면 전체를 롤백하고 예외를 올립니다."""
    started = time.monotonic()
    result = RunResult()
    session = session_factory()
    stage = "lock"
    try:
        try:
            acquire_ingestion_lock(session)
        except LockBusy:
            session.rollback()
            result.skipped = "lock_busy"
            logger.info("source_ingestion.skipped reason=lock_busy")
            return result
        now = db_utc_now(session)
        ctx = Context(session=session, settings=settings, now=now)
        reader = SourceReader(session, settings.source_schema)
        state = session.get(IngestionState, 1)
        if state is None:
            raise RuntimeError(
                "ingestion_state 행이 없습니다. alembic upgrade head를 먼저 실행하세요"
            )

        stage = "read"
        open_gaps = session.scalars(
            select(OutboxGap).where(OutboxGap.status.in_(("PENDING", "EXPIRED")))
        ).all()
        by_sequence = {gap.sequence: gap for gap in open_gaps}
        arrived = reader.outbox_by_sequences(by_sequence) if by_sequence else []
        fresh = reader.outbox_after(state.scanned_position, settings.batch_size)
        result.read = len(arrived) + len(fresh)

        stage = "process"
        for row in arrived:
            if should_stop():
                raise IngestionAborted("stop_requested")
            process_row(ctx, row, result)
            gap = by_sequence[row.sequence]
            gap.status = "RESOLVED"
            gap.resolution = "EVENT_ARRIVED"
            gap.resolved_at = now
        previous_scanned = state.scanned_position
        for row in fresh:
            if should_stop():
                raise IngestionAborted("stop_requested")
            process_row(ctx, row, result)
        if fresh:
            highest = fresh[-1].sequence
            seen = {row.sequence for row in fresh}
            for sequence in range(previous_scanned + 1, highest + 1):
                if sequence not in seen:
                    session.add(OutboxGap(sequence=sequence, status="PENDING", first_seen_at=now))
                    result.new_gaps += 1
            state.scanned_position = highest
        session.flush()
        session.execute(
            update(OutboxGap)
            .where(
                OutboxGap.status == "PENDING",
                OutboxGap.first_seen_at <= now - timedelta(seconds=settings.gap_wait_seconds),
            )
            .values(status="EXPIRED", expired_at=now)
            .execution_options(synchronize_session=False)
        )
        retry_held_for(ctx)

        stage = "commit"
        _advance_committed(session, state)
        state.last_run_at = now
        _tally(session, result, state)
        session.commit()
    except BaseException as error:
        session.rollback()
        if not isinstance(error, IngestionAborted) or str(error) != "stop_requested":
            logger.error("source_ingestion.failed stage=%s error=%s", stage, type(error).__name__)
        raise
    finally:
        session.close()
    result.elapsed_ms = int((time.monotonic() - started) * 1000)
    logger.info(
        "source_ingestion.run read=%d applied=%d duplicate=%d ignored=%d quarantined=%d held=%d "
        "new_gaps=%d pending_gaps=%d expired_gaps=%d committed=%d scanned=%d elapsed_ms=%d",
        result.read,
        result.applied,
        result.duplicate,
        result.ignored,
        result.quarantined,
        result.held,
        result.new_gaps,
        result.pending_gaps,
        result.expired_gaps,
        result.committed,
        result.scanned,
        result.elapsed_ms,
    )
    if result.expired_gaps or result.open_malformed or result.open_conflict:
        logger.warning(
            "source_ingestion.attention expired_gaps=%d open_malformed=%d open_conflict=%d",
            result.expired_gaps,
            result.open_malformed,
            result.open_conflict,
        )
    return result
