"""사건 유형별 반영 규칙 (rules.md BR2~BR7).

`handle`은 결과(`Outcome`)를 돌려주고, 반영에 성공한 경우에만 정산 스키마 행을 만듭니다.
격리·보류 행과 처리 기록은 부르는 쪽(ingest, admin)이 남깁니다.
"""

from __future__ import annotations

import hashlib
import json
from dataclasses import dataclass
from datetime import datetime
from typing import Any

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from settlement.commission_policy.models import CommissionRateVersion
from settlement.commission_policy.service import NoEffectiveRate, effective_rate_at
from settlement.source_ingestion import events
from settlement.source_ingestion.models import (
    AttributionReview,
    BackfillMarker,
    QuarantinedEvent,
    ReservationStatusHistory,
    SourceRefund,
    SourceTransaction,
    UnpaidExpiry,
)
from settlement.source_ingestion.settings import IngestionSettings
from settlement.source_ingestion.source import OutboxRow

APPLIED = "APPLIED"
DUPLICATE = "DUPLICATE"
IGNORED = "IGNORED"
QUARANTINE = "QUARANTINE"
HELD = "HELD"

MALFORMED = "MALFORMED"
CONFLICT = "CONFLICT"


@dataclass(frozen=True)
class Outcome:
    status: str
    kind: str | None = None
    reason: str | None = None
    detail: str | None = None
    reservation_id: int | None = None


@dataclass(frozen=True)
class RateOverride:
    """관리자가 지정한 수수료율 버전(BR4.2, 사람 결정 2026-11-29)."""

    version_id: int
    assigned_by: str
    reason: str


class UnknownRateVersion(LookupError):
    """지정한 수수료율 버전이 없습니다(400)."""


@dataclass
class Context:
    session: Session
    settings: IngestionSettings
    now: datetime
    rate_override: RateOverride | None = None


def _conflict(reason: str, reservation_id: int | None, detail: str | None = None) -> Outcome:
    return Outcome(QUARANTINE, CONFLICT, reason, detail, reservation_id)


def _malformed(reason: str, reservation_id: int | None, detail: str | None = None) -> Outcome:
    return Outcome(QUARANTINE, MALFORMED, reason, detail, reservation_id)


def raw_reservation_id(payload_text: str) -> int | None:
    try:
        value = json.loads(payload_text).get("reservationId")
    except ValueError, AttributeError:
        return None
    if isinstance(value, int) and not isinstance(value, bool) and 1 <= value <= events.BIGINT_MAX:
        return value
    return None


def has_open_blocker(session: Session, reservation_id: int, event_id: str) -> bool:
    """같은 예약의 미해결 형식 오류·충돌이 있는지(BR3.2). 자기 사건의 행은 빼고 봅니다."""
    found = session.scalar(
        select(QuarantinedEvent.id)
        .where(
            QuarantinedEvent.reservation_id == reservation_id,
            QuarantinedEvent.status == "OPEN",
            QuarantinedEvent.kind.in_((MALFORMED, CONFLICT)),
            QuarantinedEvent.event_id != event_id,
        )
        .limit(1)
    )
    return found is not None


def handle(ctx: Context, row: OutboxRow) -> Outcome:
    """사건 하나의 반영 규칙을 적용합니다."""
    if row.event_type not in events.MODELS:
        return Outcome(IGNORED)
    reservation_hint = raw_reservation_id(row.payload_text)
    if row.schema_version != events.SUPPORTED_SCHEMA_VERSION:
        return _malformed("UNSUPPORTED_SCHEMA_VERSION", reservation_hint)
    parsed = events.validate(row.event_type, row.payload_text)
    if isinstance(parsed, events.Invalid):
        return _malformed(parsed.reason, reservation_hint, parsed.detail)
    reservation_id = parsed.reservationId  # type: ignore[attr-defined]
    if row.event_type != events.RESERVATION_STATUS_CHANGED and has_open_blocker(
        ctx.session, reservation_id, row.event_id
    ):
        return Outcome(HELD, HELD, "RESERVATION_HAS_OPEN_QUARANTINE", None, reservation_id)
    if isinstance(parsed, events.PaymentCompleted):
        return _payment_completed(ctx, row, parsed)
    if isinstance(parsed, events.PaymentRefunded):
        return _payment_refunded(ctx, row, parsed)
    if isinstance(parsed, events.ReservationExpired):
        return _reservation_expired(ctx, row, parsed)
    if isinstance(parsed, events.ReservationStatusChanged):
        return _status_changed(ctx, row, parsed)
    if isinstance(parsed, events.SettlementBackfilled):
        return _backfilled(ctx, row, parsed)
    return Outcome(IGNORED)  # pragma: no cover - MODELS와 위 분기가 같음


# ---------- 수수료율 (BR4.2) ----------


def _rate(ctx: Context, paid_at: datetime) -> tuple[int, int] | None:
    if ctx.rate_override is not None:
        version = ctx.session.get(CommissionRateVersion, ctx.rate_override.version_id)
        if version is None:
            raise UnknownRateVersion(str(ctx.rate_override.version_id))
        return version.id, version.rate_basis_points
    try:
        found = effective_rate_at(ctx.session, paid_at)
    except NoEffectiveRate:
        return None
    return found.version_id, found.rate.basis_points


def _new_transaction(
    ctx: Context,
    *,
    origin: str,
    event_id: str,
    payment_id: int,
    reservation_id: int,
    accommodation_id: int,
    host_id: int,
    check_out_date: Any,
    amount: int,
    paid_at: datetime,
    backfilled_refund: int,
    rate: tuple[int, int],
    created_by: str | None = None,
) -> SourceTransaction:
    override = ctx.rate_override
    transaction = SourceTransaction(
        payment_id=payment_id,
        reservation_id=reservation_id,
        accommodation_id=accommodation_id,
        host_id=host_id,
        check_out_date=check_out_date,
        amount=amount,
        paid_at=paid_at,
        commission_rate_version_id=rate[0],
        commission_rate_basis_points=rate[1],
        backfilled_refund_amount=backfilled_refund,
        origin=origin,
        source_event_id=event_id,
        created_by=created_by,
        rate_assigned_by=override.assigned_by if override else None,
        rate_assignment_reason=override.reason if override else None,
        created_at=ctx.now,
    )
    ctx.session.add(transaction)
    ctx.session.flush()
    return transaction


def _find_transaction(
    session: Session, payment_id: int, reservation_id: int
) -> SourceTransaction | None:
    return session.scalar(
        select(SourceTransaction).where(
            (SourceTransaction.payment_id == payment_id)
            | (SourceTransaction.reservation_id == reservation_id)
        )
    )


def _differences(existing: SourceTransaction, values: dict[str, Any]) -> list[str]:
    return [name for name, value in values.items() if getattr(existing, name) != value]


# ---------- BR4: 결제 완료 ----------


def _payment_completed(ctx: Context, row: OutboxRow, event: events.PaymentCompleted) -> Outcome:
    values = {
        "payment_id": event.paymentId,
        "reservation_id": event.reservationId,
        "accommodation_id": event.accommodationId,
        "host_id": event.hostId,
        "check_out_date": event.checkOutDate,
        "amount": event.amount,
        "paid_at": event.paidAt,
    }
    existing = _find_transaction(ctx.session, event.paymentId, event.reservationId)
    if existing is not None:
        different = _differences(existing, values)
        if not different:
            return Outcome(DUPLICATE, reservation_id=event.reservationId)
        return _conflict("SOURCE_TRANSACTION_MISMATCH", event.reservationId, ",".join(different))
    rate = _rate(ctx, event.paidAt)
    if rate is None:
        return _conflict("NO_COMMISSION_RATE", event.reservationId)
    _new_transaction(
        ctx, origin="EVENT", event_id=row.event_id, backfilled_refund=0, rate=rate, **values
    )
    return Outcome(APPLIED, reservation_id=event.reservationId)


# ---------- BR5: 환불 ----------


def _payment_certainly_absent(session: Session, reservation_id: int) -> bool:
    marker = session.get(BackfillMarker, reservation_id)
    if marker is not None and not marker.has_payment:
        return True
    review = session.scalar(
        select(AttributionReview).where(AttributionReview.reservation_id == reservation_id)
    )
    return review is not None and review.status == "EXCLUDED"


def refunded_total(session: Session, transaction: SourceTransaction) -> int:
    refunds = session.scalar(
        select(func.coalesce(func.sum(SourceRefund.refund_amount), 0)).where(
            SourceRefund.source_transaction_id == transaction.id
        )
    )
    return int(transaction.backfilled_refund_amount) + int(refunds or 0)


def _payment_refunded(ctx: Context, row: OutboxRow, event: events.PaymentRefunded) -> Outcome:
    session = ctx.session
    existing = session.scalar(select(SourceRefund).where(SourceRefund.refund_id == event.refundId))
    if existing is not None:
        same = (
            existing.payment_id == event.paymentId
            and existing.reservation_id == event.reservationId
            and existing.refund_amount == event.refundAmount
            and existing.canceled_at == event.canceledAt
        )
        if same:
            return Outcome(DUPLICATE, reservation_id=event.reservationId)
        return _conflict("REFUND_MISMATCH", event.reservationId)
    transaction = session.scalar(
        select(SourceTransaction).where(SourceTransaction.payment_id == event.paymentId)
    )
    if transaction is None:
        if _payment_certainly_absent(session, event.reservationId):
            return _conflict("REFUND_WITHOUT_PAYMENT", event.reservationId)
        return Outcome(HELD, HELD, "PAYMENT_NOT_INGESTED", None, event.reservationId)
    if transaction.reservation_id != event.reservationId:
        return _conflict("RESERVATION_MISMATCH", event.reservationId)
    started = ctx.settings.operation_started_at
    # 초기 반영에서 만들어진 거래(BACKFILL, ADMIN)만 운영 시작 전 환불이 합산에 들어 있습니다(U7 BR6.2).
    if started is not None and transaction.origin != "EVENT" and event.canceledAt < started:
        return _conflict("REFUND_BEFORE_OPERATION_START", event.reservationId)
    if refunded_total(session, transaction) + event.refundAmount > transaction.amount:
        return _conflict("REFUND_EXCEEDS_PAYMENT", event.reservationId)
    session.add(
        SourceRefund(
            refund_id=event.refundId,
            source_transaction_id=transaction.id,
            payment_id=event.paymentId,
            reservation_id=event.reservationId,
            refund_amount=event.refundAmount,
            canceled_at=event.canceledAt,
            cancel_type=event.cancelType,
            source_event_id=row.event_id,
            created_at=ctx.now,
        )
    )
    session.flush()
    return Outcome(APPLIED, reservation_id=event.reservationId)


# ---------- BR6: 만료·상태 이력 ----------


def _reservation_expired(ctx: Context, row: OutboxRow, event: events.ReservationExpired) -> Outcome:
    session = ctx.session
    if session.get(UnpaidExpiry, event.reservationId) is not None:
        return Outcome(DUPLICATE, reservation_id=event.reservationId)
    paid = session.scalar(
        select(SourceTransaction.id).where(SourceTransaction.reservation_id == event.reservationId)
    )
    if paid is not None:
        return _conflict("EXPIRED_BUT_PAID", event.reservationId)
    session.add(
        UnpaidExpiry(
            reservation_id=event.reservationId,
            event_id=row.event_id,
            occurred_at=row.occurred_at,
            created_at=ctx.now,
        )
    )
    session.flush()
    return Outcome(APPLIED, reservation_id=event.reservationId)


def _status_changed(
    ctx: Context, row: OutboxRow, event: events.ReservationStatusChanged
) -> Outcome:
    ctx.session.add(
        ReservationStatusHistory(
            event_id=row.event_id,
            reservation_id=event.reservationId,
            previous_status=event.previousStatus,
            new_status=event.newStatus,
            cause=event.cause,
            occurred_at=row.occurred_at,
        )
    )
    ctx.session.flush()
    return Outcome(APPLIED, reservation_id=event.reservationId)


# ---------- BR7: 초기 반영 ----------


def backfill_fingerprint(event: events.SettlementBackfilled) -> str:
    attribution = event.attribution
    canonical = {
        "status": attribution.status,
        "accommodationId": attribution.accommodationId,
        "hostId": attribution.hostId,
        "issues": sorted(attribution.issues),
        "checkOutDate": event.checkOutDate.isoformat(),
        "paymentId": event.paymentId,
        "amount": event.amount,
        "paidAt": event.paidAt.isoformat() if event.paidAt else None,
        "canceled": event.canceled,
        "backfilledRefundAmount": event.backfilledRefundAmount,
    }
    text = json.dumps(canonical, sort_keys=True, separators=(",", ":"))
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def _marker(
    ctx: Context, row: OutboxRow, event: events.SettlementBackfilled, has_payment: bool
) -> None:
    ctx.session.add(
        BackfillMarker(
            reservation_id=event.reservationId,
            event_id=row.event_id,
            attribution_status=event.attribution.status,
            has_payment=has_payment,
            fingerprint=backfill_fingerprint(event),
            created_at=ctx.now,
        )
    )


def _backfilled(ctx: Context, row: OutboxRow, event: events.SettlementBackfilled) -> Outcome:
    session = ctx.session
    reservation_id = event.reservationId
    marker = session.get(BackfillMarker, reservation_id)
    if marker is not None:
        if marker.fingerprint == backfill_fingerprint(event):
            return Outcome(DUPLICATE, reservation_id=reservation_id)
        return _conflict("BACKFILL_MISMATCH", reservation_id)
    attribution = event.attribution
    payment_values = (event.paymentId, event.amount, event.paidAt)
    if attribution.status == "NEEDS_REVIEW":
        if not attribution.issues:
            return _malformed("MISSING_FIELD", reservation_id, "attribution.issues:missing")
        session.add(
            AttributionReview(
                reservation_id=reservation_id,
                event_id=row.event_id,
                check_out_date=event.checkOutDate,
                issues=",".join(sorted(set(attribution.issues))),
                proposed=json.loads(
                    event.model_dump_json(exclude={"reservationId", "checkOutDate"})
                ),
                status="OPEN",
                created_at=ctx.now,
            )
        )
        _marker(ctx, row, event, has_payment=event.paymentId is not None)
        session.flush()
        return Outcome(APPLIED, reservation_id=reservation_id)
    # CONFIRMED
    if all(value is None for value in payment_values):
        _marker(ctx, row, event, has_payment=False)
        session.flush()
        return Outcome(APPLIED, reservation_id=reservation_id)
    if (
        any(value is None for value in payment_values)
        or attribution.accommodationId is None
        or attribution.hostId is None
    ):
        return _malformed("INCOMPLETE_PAYMENT", reservation_id)
    if event.paymentId is None or event.amount is None or event.paidAt is None:  # 위 검사로 보장됨
        return _malformed("INCOMPLETE_PAYMENT", reservation_id)
    refund = event.backfilledRefundAmount or 0
    if refund > event.amount:
        return _malformed("INVALID_FIELD", reservation_id, "backfilledRefundAmount:int_range")
    values = {
        "payment_id": event.paymentId,
        "reservation_id": reservation_id,
        "accommodation_id": attribution.accommodationId,
        "host_id": attribution.hostId,
        "check_out_date": event.checkOutDate,
        "amount": event.amount,
        "paid_at": event.paidAt,
    }
    existing = _find_transaction(session, event.paymentId, reservation_id)
    if existing is not None:
        different = _differences(existing, values)
        if not different and existing.backfilled_refund_amount == refund:
            return Outcome(DUPLICATE, reservation_id=reservation_id)
        return _conflict(
            "SOURCE_TRANSACTION_MISMATCH",
            reservation_id,
            ",".join(different) or "backfilled_refund_amount",
        )
    rate = _rate(ctx, event.paidAt)
    if rate is None:
        return _conflict("NO_COMMISSION_RATE", reservation_id)
    _new_transaction(
        ctx, origin="BACKFILL", event_id=row.event_id, backfilled_refund=refund, rate=rate, **values
    )
    _marker(ctx, row, event, has_payment=True)
    session.flush()
    return Outcome(APPLIED, reservation_id=reservation_id)
