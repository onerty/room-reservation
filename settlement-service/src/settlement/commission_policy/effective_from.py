"""적용 시작 시각 해석 (BR2.6, security-design 3절).

시간대가 표시된 ISO 8601 값만 받고 UTC 초 단위로 정규화합니다.
"""

from __future__ import annotations

import re
from datetime import UTC, datetime

MIN_YEAR = 2000
MAX_YEAR = 2099

# 시는 00~23만 받습니다. Python 3.14의 fromisoformat은 24:00:00(다음 날 0시)도 받지만,
# 보낸 값과 저장 값의 표기가 달라지므로 입력에서 거부합니다.
_ISO_PATTERN = re.compile(
    r"(?P<base>[0-9]{4}-[0-9]{2}-[0-9]{2}T(?:[01][0-9]|2[0-3]):[0-9]{2}:[0-9]{2})"
    r"(?:\.(?P<fraction>[0-9]{1,6}))?"
    r"(?P<offset>Z|[+-][0-9]{2}:[0-9]{2})"
)


class InvalidEffectiveFrom(ValueError):
    """적용 시작 시각 형식이 틀렸습니다(400 VALIDATION_ERROR)."""


def parse_effective_from(text: object) -> datetime:
    """`2026-12-01T00:00:00+09:00` 같은 값을 UTC 시각(시간대 있음, 초 단위)으로 바꿉니다.

    시간대 표기가 없거나, 0이 아닌 소수 초가 있거나, 연도가 2000~2099 밖이면 거부합니다.
    """
    if not isinstance(text, str):
        raise InvalidEffectiveFrom("적용 시작 시각은 문자열이어야 합니다")
    match = _ISO_PATTERN.fullmatch(text)
    if match is None:
        raise InvalidEffectiveFrom("적용 시작 시각은 시간대가 있는 ISO 8601 형식이어야 합니다")
    fraction = match.group("fraction")
    if fraction is not None and int(fraction) != 0:
        raise InvalidEffectiveFrom("적용 시작 시각은 초 단위여야 합니다")
    offset = match.group("offset")
    normalized = match.group("base") + ("+00:00" if offset == "Z" else offset)
    try:
        parsed = datetime.fromisoformat(normalized)
    except ValueError as exc:
        raise InvalidEffectiveFrom("적용 시작 시각이 올바른 날짜·시각이 아닙니다") from exc
    in_utc = parsed.astimezone(UTC)
    if not MIN_YEAR <= in_utc.year <= MAX_YEAR:
        raise InvalidEffectiveFrom("적용 시작 시각의 연도는 2000~2099여야 합니다")
    return in_utc


def format_utc(value: datetime) -> str:
    """UTC `Z` 표기. 마이크로초가 있으면 함께 적습니다."""
    if value.tzinfo is None or value.utcoffset() is None:
        raise ValueError("시간대 없는 시각은 표기할 수 없습니다")
    in_utc = value.astimezone(UTC)
    timespec = "microseconds" if in_utc.microsecond else "seconds"
    return in_utc.replace(tzinfo=None).isoformat(timespec=timespec) + "Z"
