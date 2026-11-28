"""수수료율 관리 API: `/api/v1/admin/commission-rates` GET·POST (C7, WF1, WF2).

수정·삭제 경로는 없습니다(BR2.1). 정의되지 않은 메서드는 405입니다.
"""

from __future__ import annotations

import logging
from typing import Any

from fastapi import APIRouter, Depends
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy.orm import Session

from settlement.auth import Principal, require_admin
from settlement.commission_policy.effective_from import (
    InvalidEffectiveFrom,
    format_utc,
    parse_effective_from,
)
from settlement.commission_policy.models import CommissionRateVersion
from settlement.commission_policy.rate import CommissionRate, InvalidCommissionRate
from settlement.commission_policy.service import (
    RegistrationConflict,
    list_rate_versions,
    register_rate_version,
)
from settlement.db import get_session
from settlement.errors import VALIDATION_ERROR, VALIDATION_MESSAGE, ApiError
from settlement.request_context import clean

logger = logging.getLogger("settlement.commission_policy")

router = APIRouter(prefix="/api/v1/admin/commission-rates", tags=["commission-rates"])

CONFLICT_MESSAGES = {
    "COMMISSION_RATE_ALREADY_EFFECTIVE": "이미 적용이 시작된 시각에는 버전을 추가할 수 없습니다",
    "COMMISSION_RATE_DUPLICATE_EFFECTIVE_FROM": "같은 적용 시작 시각의 버전이 이미 있습니다",
}


class RegisterCommissionRateRequest(BaseModel):
    """엄격 요청 모델. 모르는 필드, null, 문자열이 아닌 값은 400입니다(NFR6.6)."""

    model_config = ConfigDict(extra="forbid", strict=True)

    rate: str
    effective_from: str = Field(alias="effectiveFrom")


def to_body(version: CommissionRateVersion) -> dict[str, Any]:
    return {
        "id": version.id,
        "rate": str(CommissionRate(version.rate_basis_points)),
        "effectiveFrom": format_utc(version.effective_from),
        "createdBy": version.created_by,
        "createdAt": format_utc(version.created_at),
    }


def _invalid() -> ApiError:
    return ApiError(400, VALIDATION_ERROR, VALIDATION_MESSAGE)


AdminPrincipal = Depends(require_admin)
RequestSession = Depends(get_session, scope="function")


@router.post("", status_code=201)
def register_commission_rate(
    body: RegisterCommissionRateRequest,
    principal: Principal = AdminPrincipal,
    session: Session = RequestSession,
) -> dict[str, Any]:
    try:
        rate = CommissionRate.parse(body.rate)
        effective_from = parse_effective_from(body.effective_from)
    except InvalidCommissionRate, InvalidEffectiveFrom:
        raise _invalid() from None
    try:
        version = register_rate_version(
            session, rate=rate, effective_from=effective_from, created_by=principal.subject
        )
    except RegistrationConflict as conflict:
        logger.info(
            "commission_rate.rejected code=%s effectiveFrom=%s",
            conflict.code,
            format_utc(effective_from),
        )
        raise ApiError(409, conflict.code, CONFLICT_MESSAGES[conflict.code]) from None
    # 응답을 만들기 전에 커밋합니다. 커밋이 실패하면 500이고 저장은 남지 않습니다(NFR3.3).
    session.commit()
    logger.info(
        "commission_rate.registered versionId=%s rate=%s effectiveFrom=%s createdBy=%s",
        version.id,
        CommissionRate(version.rate_basis_points),
        format_utc(version.effective_from),
        clean(version.created_by),
    )
    return to_body(version)


@router.get("")
def list_commission_rates(
    _principal: Principal = AdminPrincipal,
    session: Session = RequestSession,
) -> list[dict[str, Any]]:
    return [to_body(version) for version in list_rate_versions(session)]
