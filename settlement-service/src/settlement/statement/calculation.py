"""정산 금액 계산 (BR2, BR4.1, BR6.1, NFR2.2). 정수만 씁니다(부동소수점 없음)."""

from __future__ import annotations

from settlement.statement.models import NO_ACTION_REQUIRED, PAYOUT_PENDING, RECOVERY_PENDING

BASIS_POINTS_SCALE = 10000


def _require_int(*values: int) -> None:
    for value in values:
        if not isinstance(value, int) or isinstance(value, bool):
            raise TypeError("금액과 수수료율은 정수여야 합니다")


def commission(paid: int, refunded: int, basis_points: int) -> int:
    """floor((결제 − 누적 환불) × 수수료율). 순결제는 0 이상이므로 정수 나눗셈이 버림입니다(BR2.1)."""
    _require_int(paid, refunded, basis_points)
    net = paid - refunded
    if net < 0 or not 0 <= basis_points < BASIS_POINTS_SCALE:
        raise ValueError("순결제는 0 이상, 수수료율은 0~9999 basis points여야 합니다")
    return net * basis_points // BASIS_POINTS_SCALE


def payout(paid: int, refunded: int, basis_points: int) -> int:
    """(결제 − 누적 환불) − 수수료(BR2.2)."""
    return paid - refunded - commission(paid, refunded, basis_points)


def status_for(total: int) -> str:
    """합계 부호에 맞는 처리 전 상태(BR4.1, BR6.1)."""
    _require_int(total)
    if total > 0:
        return PAYOUT_PENDING
    if total < 0:
        return RECOVERY_PENDING
    return NO_ACTION_REQUIRED


def rate_text(basis_points: int) -> str:
    """1050 → "10.50" (계약 공통 규칙)."""
    _require_int(basis_points)
    return f"{basis_points // 100}.{basis_points % 100:02d}"
