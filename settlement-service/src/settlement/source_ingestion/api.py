"""U9 관리자 API 여섯 개 (계약 C7, NFR6.20, NFR6.21, NFR6.24).

모든 경로는 ADMIN 토큰만 받습니다(`require_admin`). 요청 본문은 엄격 모델이고 사유는 1~500자입니다.
격리 목록 응답에는 사건 본문(payload)을 넣지 않습니다.
"""

from __future__ import annotations

from datetime import date
from typing import Annotated, Any, Literal

from fastapi import APIRouter, Depends, Query, Request
from pydantic import AwareDatetime, BaseModel, ConfigDict, Field
from sqlalchemy.orm import Session

from settlement.auth import Principal, require_admin
from settlement.db import get_session
from settlement.errors import ApiError
from settlement.source_ingestion import admin
from settlement.source_ingestion.events import BIGINT_MAX, INT_MAX
from settlement.source_ingestion.models import AttributionReview, QuarantinedEvent
from settlement.source_ingestion.reconciliation import reconcile
from settlement.source_ingestion.settings import IngestionSettings

router = APIRouter(prefix="/api/v1/admin", tags=["source-ingestion"])

AdminPrincipal = Depends(require_admin)
RequestSession = Depends(get_session, scope="function")
FROM_QUERY = Query(None, alias="from")
TO_QUERY = Query(None, alias="to")
EARLIEST_DATE = date(2000, 1, 1)  # 저장 열(DATETIME·DATE) 범위 안의 업무 범위
LATEST_DATE = date(2099, 12, 31)

Reason = Annotated[str, Field(min_length=1, max_length=500)]
Id = Annotated[int, Field(strict=True, ge=1, le=BIGINT_MAX)]
Amount = Annotated[int, Field(strict=True, ge=0, le=INT_MAX)]


class QuarantineResolution(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    action: Literal["RETRY", "EXCLUDE"]
    reason: Reason
    commissionRateVersionId: Id | None = None


class AttributionResolution(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    resolution: Literal["ATTRIBUTE", "EXCLUDE"]
    reason: Reason
    hostId: Id | None = None
    accommodationId: Id | None = None
    paymentId: Id | None = None
    paidAmount: Amount | None = None
    paidAt: Annotated[AwareDatetime, Field(strict=False)] | None = (
        None  # JSON 문자열(ISO-8601) 허용
    )
    checkOutDate: Annotated[date, Field(strict=False)] | None = None
    refundAmount: Amount | None = None
    commissionRateVersionId: Id | None = None


class RollbackConfirmation(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    reason: Reason


def _settings(request: Request) -> IngestionSettings:
    settings: IngestionSettings | None = getattr(request.app.state, "ingestion_settings", None)
    if settings is None:
        raise ApiError(
            503, "INGESTION_NOT_CONFIGURED", "SETTLEMENT_SOURCE_SCHEMA가 설정되지 않았습니다"
        )
    return settings


def _api(error: admin.AdminError) -> ApiError:
    return ApiError(error.status, error.code, error.message)


def _iso(value: Any) -> str | None:
    if value is None:
        return None
    text = value.isoformat()
    return text.replace("+00:00", "Z")


def quarantine_body(row: QuarantinedEvent) -> dict[str, Any]:
    return {
        "eventId": row.event_id,
        "sequence": row.sequence,
        "eventType": row.event_type,
        "reservationId": row.reservation_id,
        "kind": row.kind,
        "reasonCode": row.reason_code,
        "detail": row.detail,
        "status": row.status,
        "createdAt": _iso(row.created_at),
        "resolvedAt": _iso(row.resolved_at),
        "resolvedBy": row.resolved_by,
    }


def review_body(row: AttributionReview) -> dict[str, Any]:
    return {
        "id": row.id,
        "reservationId": row.reservation_id,
        "checkOutDate": row.check_out_date.isoformat(),
        "issues": row.issues.split(",") if row.issues else [],
        "proposed": row.proposed,
        "status": row.status,
        "sourceTransactionId": row.source_transaction_id,
        "resolvedBy": row.resolved_by,
        "resolvedAt": _iso(row.resolved_at),
        "createdAt": _iso(row.created_at),
    }


@router.get("/quarantined-events")
def list_quarantined_events(
    request: Request,
    status: Literal["OPEN", "RESOLVED", "EXCLUDED"] = Query("OPEN"),
    kind: Literal["MALFORMED", "CONFLICT", "HELD"] | None = Query(None),
    _principal: Principal = AdminPrincipal,
    session: Session = RequestSession,
) -> list[dict[str, Any]]:
    _settings(request)
    return [quarantine_body(row) for row in admin.list_quarantined(session, status, kind)]


@router.post("/quarantined-events/{event_id}/resolution")
def resolve_quarantined_event(
    request: Request,
    event_id: Annotated[str, Field(min_length=36, max_length=36)],
    body: QuarantineResolution,
    principal: Principal = AdminPrincipal,
    session: Session = RequestSession,
) -> dict[str, Any]:
    settings = _settings(request)
    try:
        row = admin.resolve_quarantine(
            session,
            settings,
            event_id=event_id,
            action=body.action,
            reason=body.reason,
            actor=principal.subject,
            rate_version_id=body.commissionRateVersionId,
        )
    except admin.AdminError as error:
        raise _api(error) from None
    session.commit()
    return quarantine_body(row)


@router.get("/attribution-reviews")
def list_attribution_reviews(
    request: Request,
    status: Literal["OPEN", "ATTRIBUTED", "EXCLUDED"] = Query("OPEN"),
    _principal: Principal = AdminPrincipal,
    session: Session = RequestSession,
) -> list[dict[str, Any]]:
    _settings(request)
    return [review_body(row) for row in admin.list_reviews(session, status)]


@router.post("/attribution-reviews/{review_id}/resolve")
def resolve_attribution_review(
    request: Request,
    review_id: int,
    body: AttributionResolution,
    principal: Principal = AdminPrincipal,
    session: Session = RequestSession,
) -> dict[str, Any]:
    settings = _settings(request)
    attribution = None
    if body.resolution == "ATTRIBUTE":
        values = (
            body.hostId,
            body.accommodationId,
            body.paymentId,
            body.paidAmount,
            body.paidAt,
            body.checkOutDate,
            body.refundAmount,
        )
        if any(value is None for value in values):
            raise ApiError(400, "VALIDATION_ERROR", "ATTRIBUTE에는 귀속 값이 모두 필요합니다")
        if not (EARLIEST_DATE <= body.checkOutDate <= LATEST_DATE) or not (  # type: ignore[operator]
            EARLIEST_DATE <= body.paidAt.date() <= LATEST_DATE  # type: ignore[union-attr]
        ):
            raise ApiError(400, "VALIDATION_ERROR", "날짜는 2000-01-01~2099-12-31 범위여야 합니다")
        attribution = admin.Attribution(
            host_id=body.hostId,  # type: ignore[arg-type]
            accommodation_id=body.accommodationId,  # type: ignore[arg-type]
            payment_id=body.paymentId,  # type: ignore[arg-type]
            paid_amount=body.paidAmount,  # type: ignore[arg-type]
            paid_at=body.paidAt,  # type: ignore[arg-type]
            check_out_date=body.checkOutDate,  # type: ignore[arg-type]
            refund_amount=body.refundAmount,  # type: ignore[arg-type]
        )
    try:
        row = admin.resolve_attribution(
            session,
            settings,
            review_id=review_id,
            resolution=body.resolution,
            reason=body.reason,
            actor=principal.subject,
            attribution=attribution,
            rate_version_id=body.commissionRateVersionId,
        )
    except admin.AdminError as error:
        raise _api(error) from None
    session.commit()
    return review_body(row)


@router.get("/reconciliation")
def get_reconciliation(
    request: Request,
    start: date | None = FROM_QUERY,
    end: date | None = TO_QUERY,
    _principal: Principal = AdminPrincipal,
    session: Session = RequestSession,
) -> dict[str, Any]:
    return reconcile(session, _settings(request), start, end)


@router.post("/reconciliation/gaps/{sequence}/confirm-rollback")
def confirm_gap_rollback(
    request: Request,
    sequence: int,
    body: RollbackConfirmation,
    principal: Principal = AdminPrincipal,
    session: Session = RequestSession,
) -> dict[str, Any]:
    _settings(request)
    try:
        gap = admin.confirm_rollback(
            session, sequence=sequence, reason=body.reason, actor=principal.subject
        )
    except admin.AdminError as error:
        raise _api(error) from None
    session.commit()
    return {
        "sequence": gap.sequence,
        "status": gap.status,
        "resolution": gap.resolution,
        "resolvedBy": gap.resolved_by,
        "resolvedAt": _iso(gap.resolved_at),
    }
