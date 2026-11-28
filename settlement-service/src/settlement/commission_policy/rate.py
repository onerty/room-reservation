"""수수료율 값 객체 (BR1.1~BR1.3, NFR2.1).

수수료율은 0.01% 단위 정수(basis points)로 다루고, 변환과 비교에 부동소수점을 쓰지 않습니다.
"""

from __future__ import annotations

import re
from dataclasses import dataclass

MAX_BASIS_POINTS = 9999

# 계약 C7의 패턴 ^\d{1,2}(\.\d{1,2})?$ 입니다. Python의 \d는 유니코드 숫자도 받고
# $는 끝 줄바꿈 앞에서도 맞으므로, ASCII 숫자 [0-9]와 fullmatch로 같은 뜻을 정확히 씁니다.
_RATE_PATTERN = re.compile(r"(?P<whole>[0-9]{1,2})(?:\.(?P<fraction>[0-9]{1,2}))?")


class InvalidCommissionRate(ValueError):
    """수수료율 형식이나 범위가 틀렸습니다(400 VALIDATION_ERROR)."""


@dataclass(frozen=True, slots=True)
class CommissionRate:
    basis_points: int

    def __post_init__(self) -> None:
        if not isinstance(self.basis_points, int) or isinstance(self.basis_points, bool):
            raise InvalidCommissionRate("수수료율은 정수 basis points여야 합니다")
        if not 0 <= self.basis_points <= MAX_BASIS_POINTS:  # BR1.2: 0% 이상 100% 미만
            raise InvalidCommissionRate("수수료율은 0.00 이상 99.99 이하여야 합니다")

    @classmethod
    def parse(cls, text: object) -> CommissionRate:
        """소수점 둘째 자리까지의 십진 문자열을 받습니다. 숫자 타입은 거부합니다(BR1.1)."""
        if not isinstance(text, str):
            raise InvalidCommissionRate("수수료율은 문자열이어야 합니다")
        match = _RATE_PATTERN.fullmatch(text)
        if match is None:
            raise InvalidCommissionRate(
                "수수료율은 소수점 둘째 자리까지의 숫자 문자열이어야 합니다"
            )
        whole = int(match.group("whole"))
        fraction = (match.group("fraction") or "").ljust(2, "0")
        return cls(whole * 100 + int(fraction))

    def __str__(self) -> str:
        """항상 소수점 둘째 자리까지 표기합니다. 1050 → "10.50", 0 → "0.00"."""
        whole, fraction = divmod(self.basis_points, 100)
        return f"{whole}.{fraction:02d}"
