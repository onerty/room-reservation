"""관리자 처리 (rules.md BR1.6, BR3.3, BR4.2, BR8, NFR6.21, NFR6.25).

모든 처리는 수집 잠금(5초 대기)을 잡고 실행합니다. 수행자는 토큰 sub, 시각은 DB 시각, 사유는 필수입니다.
처리 뒤에는 그 예약의 보류 사건을 다시 처리합니다(BR3.3, BR8.1).
"""

from __future__ import annotations

import logging
from dataclasses import dataclass
from datetime import date, datetime

from sqlalchemy import select
from sqlalchemy.orm import Session

from settlement.db import db_utc_now
from settlement.request_context import clean
from settlement.source_ingestion import handlers
from settlement.source_ingestion.handlers import Context, RateOverride, UnknownRateVersion
from settlement.source_ingestion.ingest import LockBusy, acquire_ingestion_lock, retry_held_for
from settlement.source_ingestion.models import (
    AttributionReview,
    OutboxGap,
    ProcessedEvent,
    QuarantinedEvent,
    SourceTransaction,
)
from settlement.source_ingestion.settings import IngestionSettings
from settlement.source_ingestion.source import SourceReader

logger = logging.getLogger("settlement.source_ingestion")


class AdminError(Exception):
    def __init__(self, status: int, code: str, message: str) -> None:
        super().__init__(code)
        self.status = status
        self.code = code
        self.message = message


BUSY = AdminError(409, "INGESTION_BUSY", "수집이 진행 중입니다. 잠시 뒤 다시 시도하세요")


def _lock(session: Session) -> datetime:
    try:
        acquire_ingestion_lock(session)
    except LockBusy:
        raise AdminError(BUSY.status, BUSY.code, BUSY.message) from None
    return db_utc_now(session)


def _log(action: str, target: object, result: str) -> None:
    logger.info(
        "source_ingestion.admin action=%s target=%s result=%s", action, clean(target), result
    )


# ---------- 격리 사건 재처리·제외 (BR3.3) ----------


def resolve_quarantine(
    session: Session,
    settings: IngestionSettings,
    *,
    event_id: str,
    action: str,
    reason: str,
    actor: str,
    rate_version_id: int | None = None,
) -> QuarantinedEvent:
    now = _lock(session)
    target = session.scalar(
        select(QuarantinedEvent).where(
            QuarantinedEvent.event_id == event_id, QuarantinedEvent.status == "OPEN"
        )
    )
    if target is None:
        exists = session.scalar(
            select(QuarantinedEvent.id).where(QuarantinedEvent.event_id == event_id).limit(1)
        )
        if exists is None:
            raise AdminError(404, "NOT_FOUND", "격리 사건이 없습니다")
        raise AdminError(409, "ALREADY_RESOLVED", "이미 처리된 사건입니다")
    processed = session.get(ProcessedEvent, event_id)
    if action == "EXCLUDE":
        target.status = "EXCLUDED"
        _close(target, now, actor, reason)
        if processed is not None:
            processed.outcome = "EXCLUDED"
        session.flush()
        _after(session, settings, now, target.reservation_id)
        _log("exclude", event_id, "ok")
        return target
    row = SourceReader(session, settings.source_schema).outbox_by_sequence(target.sequence)
    if row is None or row.event_id != event_id:
        raise AdminError(409, "RETRY_FAILED", "아웃박스에서 사건을 다시 읽지 못했습니다")
    override = RateOverride(rate_version_id, actor, reason) if rate_version_id is not None else None
    ctx = Context(session=session, settings=settings, now=now, rate_override=override)
    savepoint = session.begin_nested()
    try:
        outcome = handlers.handle(ctx, row)
    except UnknownRateVersion:
        savepoint.rollback()
        raise AdminError(400, "VALIDATION_ERROR", "수수료율 버전이 없습니다") from None
    if outcome.status in (handlers.QUARANTINE, handlers.HELD):
        savepoint.rollback()
        _log("retry", event_id, "conflict")
        raise AdminError(409, "RETRY_FAILED", f"다시 처리해도 반영되지 않습니다({outcome.reason})")
    savepoint.commit()
    target.status = "RESOLVED"
    _close(target, now, actor, reason)
    if processed is not None:
        processed.outcome = "APPLIED" if outcome.status == handlers.APPLIED else outcome.status
    session.flush()
    _after(session, settings, now, target.reservation_id)
    _log("retry", event_id, "ok")
    return target


def _close(
    target: QuarantinedEvent | AttributionReview, now: datetime, actor: str, reason: str
) -> None:
    target.resolved_at = now
    target.resolved_by = actor[:64]
    target.resolution_reason = reason[:500]


def _after(
    session: Session, settings: IngestionSettings, now: datetime, reservation_id: int | None
) -> None:
    if reservation_id is not None:
        retry_held_for(Context(session=session, settings=settings, now=now), reservation_id)
        session.flush()


def list_quarantined(
    session: Session, status: str = "OPEN", kind: str | None = None
) -> list[QuarantinedEvent]:
    query = select(QuarantinedEvent).where(QuarantinedEvent.status == status)
    if kind is not None:
        query = query.where(QuarantinedEvent.kind == kind)
    return list(session.scalars(query.order_by(QuarantinedEvent.sequence).limit(500)))


# ---------- 귀속 확인 (BR8) ----------


@dataclass(frozen=True)
class Attribution:
    host_id: int
    accommodation_id: int
    payment_id: int
    paid_amount: int
    paid_at: datetime
    check_out_date: date
    refund_amount: int


def resolve_attribution(
    session: Session,
    settings: IngestionSettings,
    *,
    review_id: int,
    resolution: str,
    reason: str,
    actor: str,
    attribution: Attribution | None = None,
    rate_version_id: int | None = None,
) -> AttributionReview:
    now = _lock(session)
    review = session.get(AttributionReview, review_id)
    if review is None:
        raise AdminError(404, "NOT_FOUND", "귀속 확인 건이 없습니다")
    if review.status != "OPEN":
        raise AdminError(409, "ALREADY_RESOLVED", "이미 처리된 귀속 확인 건입니다")
    if resolution == "EXCLUDE":
        review.status = "EXCLUDED"
        _close(review, now, actor, reason)
        session.flush()
        _after(session, settings, now, review.reservation_id)
        _log("exclude", review_id, "ok")
        return review
    if attribution is None:
        raise AdminError(400, "VALIDATION_ERROR", "귀속 값이 모두 필요합니다")
    if attribution.refund_amount > attribution.paid_amount:
        raise AdminError(400, "VALIDATION_ERROR", "환불 금액은 결제 금액보다 클 수 없습니다")
    duplicate = session.scalar(
        select(SourceTransaction.id).where(
            (SourceTransaction.payment_id == attribution.payment_id)
            | (SourceTransaction.reservation_id == review.reservation_id)
        )
    )
    if duplicate is not None:
        raise AdminError(
            409, "PAYMENT_ALREADY_INGESTED", "이 결제나 예약의 원천 거래가 이미 있습니다"
        )
    override = RateOverride(rate_version_id, actor, reason) if rate_version_id is not None else None
    ctx = Context(session=session, settings=settings, now=now, rate_override=override)
    try:
        rate = handlers._rate(ctx, attribution.paid_at)  # noqa: SLF001  같은 패키지의 수수료율 규칙(BR4.2)
    except UnknownRateVersion:
        raise AdminError(400, "VALIDATION_ERROR", "수수료율 버전이 없습니다") from None
    if rate is None:
        raise AdminError(
            409, "NO_COMMISSION_RATE", "결제 시각에 유효한 수수료율이 없습니다. 버전을 지정하세요"
        )
    transaction = handlers._new_transaction(  # noqa: SLF001
        ctx,
        origin="ADMIN",
        event_id=review.event_id,
        payment_id=attribution.payment_id,
        reservation_id=review.reservation_id,
        accommodation_id=attribution.accommodation_id,
        host_id=attribution.host_id,
        check_out_date=attribution.check_out_date,
        amount=attribution.paid_amount,
        paid_at=attribution.paid_at,
        backfilled_refund=attribution.refund_amount,
        rate=rate,
        created_by=actor[:64],
    )
    review.status = "ATTRIBUTED"
    review.source_transaction_id = transaction.id
    _close(review, now, actor, reason)
    session.flush()
    _after(session, settings, now, review.reservation_id)
    _log("attribute", review_id, "ok")
    return review


def list_reviews(session: Session, status: str = "OPEN") -> list[AttributionReview]:
    return list(
        session.scalars(
            select(AttributionReview)
            .where(AttributionReview.status == status)
            .order_by(AttributionReview.check_out_date, AttributionReview.id)
            .limit(500)
        )
    )


# ---------- 빈틈 롤백 확인 (BR1.6) ----------


def confirm_rollback(session: Session, *, sequence: int, reason: str, actor: str) -> OutboxGap:
    now = _lock(session)
    gap = session.get(OutboxGap, sequence)
    if gap is None:
        raise AdminError(404, "NOT_FOUND", "빈틈이 없습니다")
    if gap.status == "RESOLVED":
        raise AdminError(409, "ALREADY_RESOLVED", "이미 해결된 빈틈입니다")
    if gap.status != "EXPIRED":
        raise AdminError(409, "GAP_NOT_EXPIRED", "만료된 빈틈만 롤백으로 확인할 수 있습니다")
    gap.status = "RESOLVED"
    gap.resolution = "ROLLBACK_CONFIRMED"
    gap.resolved_at = now
    gap.resolved_by = actor[:64]
    gap.reason = reason[:500]
    session.flush()
    _log("confirm_rollback", sequence, "ok")
    return gap
