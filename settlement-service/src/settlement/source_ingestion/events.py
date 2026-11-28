"""사건 본문 검증 (계약 C2, BR2.2, BR2.3, BR3.1, NFR6.24).

- 유형마다 엄격 모델 하나입니다. 처음 보는 필드는 무시합니다(C2 처리 규칙).
- 정수 범위·문자열 길이는 저장 열의 범위입니다(BR3.1). 범위를 넘으면 형식 오류입니다.
- 오류 결과에는 필드 이름과 오류 종류만 담고, 입력값은 버립니다(NFR6.24).
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import date
from typing import Annotated, Literal

from pydantic import AwareDatetime, BaseModel, ConfigDict, Field, ValidationError

BIGINT_MAX = 2**63 - 1
INT_MAX = 2**31 - 1

Id = Annotated[int, Field(strict=True, ge=1, le=BIGINT_MAX)]
Amount = Annotated[int, Field(strict=True, ge=0, le=INT_MAX)]
PositiveAmount = Annotated[int, Field(strict=True, ge=1, le=INT_MAX)]
Status = Literal["PENDING", "RESERVED", "CANCELED"]  # 기존 ReservationStatus 계약 값(BR2.3)

PAYMENT_COMPLETED = "PAYMENT_COMPLETED"
PAYMENT_REFUNDED = "PAYMENT_REFUNDED"
RESERVATION_EXPIRED = "RESERVATION_EXPIRED"
RESERVATION_STATUS_CHANGED = "RESERVATION_STATUS_CHANGED"
SETTLEMENT_BACKFILLED = "SETTLEMENT_BACKFILLED"
SUPPORTED_SCHEMA_VERSION = 1


class _Payload(BaseModel):
    model_config = ConfigDict(strict=True, extra="ignore", frozen=True)


class PaymentCompleted(_Payload):
    reservationId: Id
    accommodationId: Id
    hostId: Id
    checkOutDate: date
    paymentId: Id
    amount: Amount
    paidAt: AwareDatetime


class PaymentRefunded(_Payload):
    reservationId: Id
    paymentId: Id
    refundId: Id
    refundAmount: PositiveAmount
    canceledAt: AwareDatetime
    cancelType: Literal["CUSTOMER_CANCEL"]


class ReservationExpired(_Payload):
    reservationId: Id
    cancelType: Literal["UNPAID_EXPIRED"]


class ReservationStatusChanged(_Payload):
    reservationId: Id
    previousStatus: Status | None
    newStatus: Status
    cause: Literal["CREATED", "PAID", "CUSTOMER_CANCEL", "UNPAID_EXPIRED"]


Issue = Literal["MISSING_HOST_LINK", "STATUS_MISMATCH", "CANCEL_UNCERTAIN", "AMOUNT_MISMATCH"]


class BackfillAttribution(_Payload):
    status: Literal["CONFIRMED", "NEEDS_REVIEW"]
    accommodationId: Id | None = None
    hostId: Id | None = None
    issues: list[Issue] = Field(default_factory=list, max_length=4)


class SettlementBackfilled(_Payload):
    reservationId: Id
    checkOutDate: date
    attribution: BackfillAttribution
    paymentId: Id | None = None
    amount: Amount | None = None
    paidAt: AwareDatetime | None = None
    canceled: bool | None = None
    backfilledRefundAmount: Amount | None = None


MODELS: dict[str, type[_Payload]] = {
    PAYMENT_COMPLETED: PaymentCompleted,
    PAYMENT_REFUNDED: PaymentRefunded,
    RESERVATION_EXPIRED: ReservationExpired,
    RESERVATION_STATUS_CHANGED: ReservationStatusChanged,
    SETTLEMENT_BACKFILLED: SettlementBackfilled,
}


@dataclass(frozen=True)
class Invalid:
    """형식 오류. reason은 MISSING_FIELD 또는 INVALID_FIELD, detail은 필드 이름과 오류 종류뿐입니다."""

    reason: str
    detail: str


def _error_kind(error_type: str) -> str:
    if error_type == "missing":
        return "missing"
    if error_type in ("less_than_equal", "greater_than_equal", "less_than", "greater_than"):
        return "int_range"
    if error_type in ("literal_error", "enum"):
        return "enum"
    if error_type.startswith("string_") or error_type == "too_long":
        return "length"
    if "date" in error_type or "timezone" in error_type:
        return "datetime"
    return "type"


def validate(event_type: str, payload_text: str) -> _Payload | Invalid:
    model = MODELS[event_type]
    try:
        return model.model_validate_json(payload_text)
    except ValidationError as error:
        problems = []
        missing = False
        for item in error.errors(include_input=False, include_url=False, include_context=False):
            field = ".".join(str(part) for part in item["loc"]) or "-"
            kind = _error_kind(item["type"])
            missing = missing or kind == "missing"
            problems.append(f"{field}:{kind}")
        detail = ",".join(problems)[:500]
        return Invalid("MISSING_FIELD" if missing else "INVALID_FIELD", detail)
