"""정산서 API (계약 C7·C8, functional-spec 2절, NFR6.26~NFR6.29).

관리자 경로는 `require_admin`, 호스트 경로는 `require_host`입니다. 호스트에게 남의 정산서·초안은 404입니다.
바꾸는 요청은 READ COMMITTED 세션에서 정산서 행을 잠근 뒤 `If-Match` version과 비교합니다.
"""

from __future__ import annotations

from datetime import date
from typing import Annotated, Any, Literal

from fastapi import APIRouter, Depends, Header, Query, Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field, StringConstraints
from sqlalchemy import select
from sqlalchemy.orm import Session, sessionmaker

from settlement.auth import Principal, require_admin, require_host
from settlement.db import db_utc_now, get_session
from settlement.errors import ApiError, error_body
from settlement.source_ingestion.settings import IngestionSettings
from settlement.statement import months, service, views, warnings
from settlement.statement.aggregate import Actor
from settlement.statement.generation import generate_month
from settlement.statement.jobs_lock import JobsBusy, LockLost, statement_job_lock
from settlement.statement.models import DRAFT, SettlementStatement
from settlement.statement.settings import StatementSettings

admin_router = APIRouter(prefix="/api/v1/admin/statements", tags=["statements"])
host_router = APIRouter(prefix="/api/v1/host/statements", tags=["statements"])

AdminPrincipal = Depends(require_admin)
HostPrincipal = Depends(require_host)
RequestSession = Depends(get_session, scope="function")
IfMatch = Header(alias="If-Match")
StatusLiteral = Literal[
    "DRAFT", "PAYOUT_PENDING", "RECOVERY_PENDING", "NO_ACTION_REQUIRED", "PAID", "RECOVERED"
]
LIMIT_QUERY = Query(50, ge=1, le=200)
OFFSET_QUERY = Query(0, ge=0)
TARGET_MONTH_QUERY = Query(None, alias="targetMonth")
STATUS_QUERY = Query(None)
OVERDUE_QUERY = Query(None)

Reason = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=500)]
Memo = Annotated[str, Field(max_length=500)]
MonthText = Annotated[str, StringConstraints(pattern=r"^\d{4}-\d{2}$")]


class ConfirmBody(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    overrideReason: Reason | None = None


class PayoutBody(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    recordType: Literal["PAID", "RECOVERED"]
    memo: Memo | None = None


class DraftsBody(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    targetMonth: MonthText


def _statement_sessions(request: Request) -> sessionmaker[Session]:
    factory: sessionmaker[Session] = request.app.state.statement_session_factory
    return factory


def _ingestion(request: Request) -> IngestionSettings | None:
    return getattr(request.app.state, "ingestion_settings", None)


def _statement_settings(request: Request) -> StatementSettings:
    settings: StatementSettings | None = getattr(request.app.state, "statement_settings", None)
    return settings or StatementSettings()


def _version(if_match: str) -> int:
    value = if_match.strip()
    if value.startswith("W/"):
        value = value[2:]
    value = value.strip('"')
    if not value.isdigit() or int(value) < 1 or len(value) > 9:
        raise ApiError(400, "VALIDATION_ERROR", "If-Match에는 정산서 version을 넣어야 합니다")
    return int(value)


def _month(text: str | None) -> date | None:
    if text is None:
        return None
    try:
        return months.parse_month(text)
    except ValueError:
        raise ApiError(400, "VALIDATION_ERROR", "대상 월은 YYYY-MM 형식이어야 합니다") from None


def _error(error: service.StatementError) -> JSONResponse:
    body: dict[str, Any] = error_body(error.code, error.message)
    if error.details:
        body.update(error.details)
    return JSONResponse(body, status_code=error.status)


def _with_etag(body: dict[str, Any], status_code: int = 200) -> JSONResponse:
    return JSONResponse(body, status_code=status_code, headers={"ETag": f'"{body["version"]}"'})


def _actor(principal: Principal) -> Actor:
    return Actor("ADMIN", principal.subject)


# ---------- 관리자 ----------


@admin_router.get("")
def list_statements(
    target_month: str | None = TARGET_MONTH_QUERY,
    status: StatusLiteral | None = STATUS_QUERY,
    overdue: bool | None = OVERDUE_QUERY,
    limit: int = LIMIT_QUERY,
    offset: int = OFFSET_QUERY,
    _principal: Principal = AdminPrincipal,
    session: Session = RequestSession,
) -> list[dict[str, Any]]:
    now = db_utc_now(session)
    query = select(SettlementStatement)
    month = _month(target_month)
    if month is not None:
        query = query.where(SettlementStatement.target_month == month)
    if status is not None:
        query = query.where(SettlementStatement.status == status)
    if overdue is not None:
        today = months.kst_date(now)
        condition = (SettlementStatement.status == DRAFT) & (
            SettlementStatement.payout_due_date <= today
        )
        query = query.where(condition if overdue else ~condition)
    query = (
        query.order_by(SettlementStatement.target_month.desc(), SettlementStatement.id)
        .limit(limit)
        .offset(offset)
    )
    return [views.summary(statement, now, admin=True) for statement in session.scalars(query)]


@admin_router.post("/drafts")
def generate_drafts(
    request: Request,
    body: DraftsBody,
    principal: Principal = AdminPrincipal,
) -> dict[str, Any]:
    factory = _statement_sessions(request)
    try:
        target_month = months.parse_month(body.targetMonth)
    except ValueError:
        raise ApiError(400, "VALIDATION_ERROR", "대상 월은 YYYY-MM 형식이어야 합니다") from None
    with factory() as session:
        now = db_utc_now(session)
    started = months.operation_start_month(_statement_settings(request).operation_started_at)
    if not months.is_completed(target_month, now) or (
        started is not None and target_month < started
    ):
        raise ApiError(
            400, "VALIDATION_ERROR", "끝난 달이면서 운영 시작 월 이후인 달만 생성할 수 있습니다"
        )
    try:
        with statement_job_lock(request.app.state.engine) as lock:
            result = generate_month(factory, lock, target_month, _actor(principal))
    except JobsBusy:
        raise ApiError(
            409, "STATEMENT_JOBS_BUSY", "정산서 작업이 실행 중입니다. 잠시 뒤 다시 시도하세요"
        ) from None
    except LockLost:
        raise ApiError(
            503, "STATEMENT_JOBS_UNAVAILABLE", "정산서 작업 잠금을 잃었습니다. 다시 시도하세요"
        ) from None
    return {
        "targetMonth": months.format_month(result.target_month),
        "created": result.created,
        "refreshed": result.refreshed,
        "carryovers": result.carryovers,
        "failed": result.failed,
        "completed": result.completed,
    }


@admin_router.get("/{statement_id}")
def get_statement(
    request: Request,
    statement_id: int,
    _principal: Principal = AdminPrincipal,
    session: Session = RequestSession,
) -> JSONResponse:
    statement = session.get(SettlementStatement, statement_id)
    if statement is None:
        raise ApiError(404, "NOT_FOUND", "정산서가 없습니다")
    now = db_utc_now(session)
    found: list[dict[str, Any]] | None = None
    failed = False
    try:
        found = warnings.build(session, statement, _ingestion(request)).all()
    except warnings.WarningsUnavailable:
        failed = True
    return _with_etag(
        views.detail(session, statement, now, admin=True, warnings=found, warnings_error=failed)
    )


@admin_router.post("/{statement_id}/confirm")
def confirm_statement(
    request: Request,
    statement_id: int,
    if_match: str = IfMatch,
    body: ConfirmBody | None = None,
    principal: Principal = AdminPrincipal,
) -> JSONResponse:
    version = _version(if_match)
    factory = _statement_sessions(request)
    with factory() as session:
        try:
            with session.begin():
                statement = service.confirm(
                    session,
                    statement_id,
                    expected_version=version,
                    actor=_actor(principal),
                    override_reason=body.overrideReason if body else None,
                    ingestion=_ingestion(request),
                )
        except service.StatementError as error:
            return _error(error)
        now = db_utc_now(session)
        return _with_etag(views.detail(session, statement, now, admin=True))


@admin_router.post("/{statement_id}/payout-records")
def record_payout(
    request: Request,
    statement_id: int,
    body: PayoutBody,
    if_match: str = IfMatch,
    principal: Principal = AdminPrincipal,
) -> JSONResponse:
    version = _version(if_match)
    factory = _statement_sessions(request)
    with factory() as session:
        try:
            with session.begin():
                record = service.record_payout(
                    session,
                    statement_id,
                    expected_version=version,
                    record_type=body.recordType,
                    memo=body.memo,
                    actor=_actor(principal),
                )
                statement = session.get(SettlementStatement, statement_id)
        except service.StatementError as error:
            return _error(error)
        if statement is None:  # 같은 트랜잭션에서 잠근 행이므로 생기지 않습니다.
            raise ApiError(404, "NOT_FOUND", "정산서가 없습니다")
        return JSONResponse(
            {
                "statementId": statement.id,
                "recordType": record.record_type,
                "processedAmount": record.processed_amount,
                "recordedAt": views.iso(record.recorded_at),
                "recordedBy": record.recorded_by,
                "memo": record.memo,
                "status": statement.status,
                "version": statement.version,
            },
            status_code=201,
            headers={"ETag": f'"{statement.version}"'},
        )


# ---------- 호스트 ----------


@host_router.get("")
def list_my_statements(
    limit: int = LIMIT_QUERY,
    offset: int = OFFSET_QUERY,
    principal: Principal = HostPrincipal,
    session: Session = RequestSession,
) -> list[dict[str, Any]]:
    now = db_utc_now(session)
    query = (
        select(SettlementStatement)
        .where(
            SettlementStatement.host_id == principal.host_id, SettlementStatement.status != DRAFT
        )
        .order_by(SettlementStatement.target_month.desc(), SettlementStatement.id)
        .limit(limit)
        .offset(offset)
    )
    return [views.summary(statement, now, admin=False) for statement in session.scalars(query)]


@host_router.get("/{statement_id}")
def get_my_statement(
    statement_id: int,
    principal: Principal = HostPrincipal,
    session: Session = RequestSession,
) -> JSONResponse:
    statement = session.get(SettlementStatement, statement_id)
    if statement is None or statement.host_id != principal.host_id or statement.status == DRAFT:
        raise ApiError(404, "NOT_FOUND", "정산서가 없습니다")
    return _with_etag(views.detail(session, statement, db_utc_now(session), admin=False))
