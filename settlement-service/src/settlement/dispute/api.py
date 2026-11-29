"""이의 API (계약 C7·C8, functional-spec 2절, NFR6.31~NFR6.35, NFR7.74~NFR7.75).

- 호스트 경로는 `require_host`, 관리자 경로는 `require_admin`입니다.
- 바꾸는 요청은 U10 정산서 세션 팩토리(READ COMMITTED)와 `session.begin()` 안에서 처리합니다.
- 성공 로그는 커밋한 뒤 남기고, 내용·사유·금액은 로그에 넣지 않습니다.
"""

from __future__ import annotations

import logging
from typing import Annotated, Any, Literal, cast

from fastapi import APIRouter, Depends, Path, Query, Request
from fastapi.responses import JSONResponse
from pydantic import AfterValidator, BaseModel, ConfigDict, Field, StrictInt, model_validator
from sqlalchemy.orm import Session, sessionmaker

from settlement.auth import Principal, require_admin, require_host
from settlement.dispute import service
from settlement.dispute.models import CONTENT_MAX, REASON_MAX, SettlementDispute
from settlement.errors import error_body
from settlement.statement import months, views
from settlement.statement.aggregate import Actor
from settlement.statement.service import StatementError

logger = logging.getLogger("statement.dispute")

admin_router = APIRouter(prefix="/api/v1/admin/disputes", tags=["disputes"])
host_router = APIRouter(prefix="/api/v1/host/statements", tags=["disputes"])

AdminPrincipal = Depends(require_admin)
HostPrincipal = Depends(require_host)
ID_MAX = 2**63 - 1
AMOUNT_MAX = 2**31 - 1
StatementId = Annotated[int, Path(ge=1, le=ID_MAX)]
DisputeId = Annotated[int, Path(ge=1, le=ID_MAX)]
STATUS_QUERY = Query(None)
STATEMENT_ID_QUERY = Query(None, alias="statementId", ge=1, le=ID_MAX)
LIMIT_QUERY = Query(50, ge=1, le=service.LIST_LIMIT_MAX)
OFFSET_QUERY = Query(0, ge=0)


def _not_blank(value: str) -> str:
    if not value.strip():
        raise ValueError("공백만은 안 됩니다")
    return value  # 원문 그대로 저장합니다(security-design 2절).


Content = Annotated[str, Field(min_length=1, max_length=CONTENT_MAX), AfterValidator(_not_blank)]
Reason = Annotated[str, Field(min_length=1, max_length=REASON_MAX), AfterValidator(_not_blank)]
Amount = Annotated[StrictInt, Field(ge=-AMOUNT_MAX, le=AMOUNT_MAX)]


class SubmitBody(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    content: Content


class DecisionBody(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    decision: Literal["APPROVE", "REJECT"]
    reason: Reason
    adjustmentAmount: Amount | None = None

    @model_validator(mode="after")
    def _amount_matches_decision(self) -> DecisionBody:
        if self.decision == "APPROVE" and not self.adjustmentAmount:
            raise ValueError("승인에는 0이 아닌 adjustmentAmount가 필요합니다")
        if self.decision == "REJECT" and self.adjustmentAmount is not None:
            raise ValueError("반려에는 adjustmentAmount가 없어야 합니다")
        return self


def _sessions(request: Request) -> sessionmaker[Session]:
    factory: sessionmaker[Session] = request.app.state.statement_session_factory
    return factory


def _error(error: StatementError) -> JSONResponse:
    return JSONResponse(error_body(error.code, error.message), status_code=error.status)


def _reason(error: StatementError) -> str:
    return getattr(error, "log_reason", error.code.lower())


def dispute_body(dispute: SettlementDispute) -> dict[str, Any]:
    return {
        "id": dispute.id,
        "statementId": dispute.statement_id,
        "hostId": dispute.host_id,
        "content": dispute.content,
        "status": dispute.status,
        "decisionReason": dispute.decision_reason,
        "adjustmentAmount": dispute.adjustment_amount,
        "adjustmentId": dispute.adjustment_id,
        "submittedAt": views.iso(dispute.submitted_at),
        "decidedAt": views.iso(dispute.decided_at),
        "decidedBy": dispute.decided_by,
    }


def _row_body(row: service.DisputeRow) -> dict[str, Any]:
    body = dispute_body(row.dispute)
    body.update(
        {
            "accommodationId": row.accommodation_id,
            "targetMonth": months.format_month(row.target_month),
            "statementStatus": row.statement_status,
        }
    )
    return body


# ---------- 호스트 (C8) ----------


@host_router.post("/{statement_id}/disputes")
def submit_dispute(
    request: Request,
    statement_id: StatementId,
    body: SubmitBody,
    principal: Principal = HostPrincipal,
) -> JSONResponse:
    host_id = cast(int, principal.host_id)  # require_host가 None이 아님을 보장합니다.
    with _sessions(request)() as session:
        try:
            with session.begin():
                dispute = service.submit(session, statement_id, host_id, body.content)
        except StatementError as error:
            logger.info(
                "statement.dispute result=rejected statementId=%s reason=%s",
                statement_id,
                _reason(error),
            )
            return _error(error)
    logger.info(
        "statement.dispute result=submitted disputeId=%s statementId=%s",
        dispute.id,
        dispute.statement_id,
    )
    return JSONResponse(
        {
            "id": dispute.id,
            "statementId": dispute.statement_id,
            "status": dispute.status,
            "submittedAt": views.iso(dispute.submitted_at),
        },
        status_code=201,
    )


# ---------- 관리자 (C7) ----------


@admin_router.get("")
def list_disputes(
    request: Request,
    status: Literal["SUBMITTED", "APPROVED", "REJECTED"] | None = STATUS_QUERY,
    statement_id: int | None = STATEMENT_ID_QUERY,
    limit: int = LIMIT_QUERY,
    offset: int = OFFSET_QUERY,
    _principal: Principal = AdminPrincipal,
) -> list[dict[str, Any]]:
    with _sessions(request)() as session:
        rows = service.list_disputes(
            session, status=status, statement_id=statement_id, limit=limit, offset=offset
        )
        return [_row_body(row) for row in rows]


@admin_router.post("/{dispute_id}/decision")
def decide_dispute(
    request: Request,
    dispute_id: DisputeId,
    body: DecisionBody,
    principal: Principal = AdminPrincipal,
) -> JSONResponse:
    with _sessions(request)() as session:
        try:
            with session.begin():
                dispute = service.decide(
                    session,
                    dispute_id,
                    decision=body.decision,
                    reason=body.reason,
                    amount=body.adjustmentAmount,
                    actor=Actor("ADMIN", principal.subject),
                )
        except StatementError as error:
            logger.info(
                "statement.dispute result=decision_refused disputeId=%s reason=%s",
                dispute_id,
                _reason(error),
            )
            return _error(error)
    if dispute.status == "APPROVED":
        logger.info(
            "statement.dispute result=approved disputeId=%s statementId=%s adjustmentId=%s",
            dispute.id,
            dispute.statement_id,
            dispute.adjustment_id,
        )
    else:
        logger.info(
            "statement.dispute result=rejected_decision disputeId=%s statementId=%s",
            dispute.id,
            dispute.statement_id,
        )
    return JSONResponse(dispute_body(dispute))
