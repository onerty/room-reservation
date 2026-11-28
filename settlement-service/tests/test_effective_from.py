"""적용 시작 시각 해석 (BR2.6, security-design 3절)."""

from __future__ import annotations

from datetime import UTC, datetime, timedelta, timezone

import pytest

from settlement.commission_policy.effective_from import (
    InvalidEffectiveFrom,
    format_utc,
    parse_effective_from,
)


@pytest.mark.parametrize(
    ("text", "expected"),
    [
        ("2026-12-01T00:00:00Z", datetime(2026, 12, 1, 0, 0, 0, tzinfo=UTC)),
        ("2026-12-01T00:00:00+09:00", datetime(2026, 11, 30, 15, 0, 0, tzinfo=UTC)),
        ("2026-12-01T00:00:00-05:30", datetime(2026, 12, 1, 5, 30, 0, tzinfo=UTC)),
        ("2026-12-01T00:00:00.000Z", datetime(2026, 12, 1, 0, 0, 0, tzinfo=UTC)),
        ("2000-01-01T00:00:00Z", datetime(2000, 1, 1, tzinfo=UTC)),
        ("2099-12-31T23:59:59Z", datetime(2099, 12, 31, 23, 59, 59, tzinfo=UTC)),
    ],
)
def test_parse_accepts_offset_and_normalizes_to_utc(text: str, expected: datetime) -> None:
    parsed = parse_effective_from(text)
    assert parsed == expected
    assert parsed.tzinfo is UTC
    assert parsed.microsecond == 0


@pytest.mark.parametrize(
    "text",
    [
        "2026-12-01T00:00:00",  # 시간대 없음
        "2026-12-01T00:00:00.5Z",  # 소수 초
        "2026-12-01T00:00:00.000001+09:00",
        "1999-12-31T23:59:59Z",
        "2100-01-01T00:00:00Z",
        "2026-12-01",
        "2026-12-01 00:00:00Z",
        "2026-02-30T00:00:00Z",
        "2026-12-01T24:00:00Z",
        "2026-12-01T00:00:00+24:00",
        "2026-12-01T00:00:00z",
        "",
    ],
)
def test_parse_rejects_invalid_values(text: str) -> None:
    with pytest.raises(InvalidEffectiveFrom):
        parse_effective_from(text)


@pytest.mark.parametrize("value", [None, 1764547200, datetime(2026, 12, 1, tzinfo=UTC)])
def test_parse_rejects_non_string(value: object) -> None:
    with pytest.raises(InvalidEffectiveFrom):
        parse_effective_from(value)


def test_format_utc_uses_z_suffix() -> None:
    kst = timezone(timedelta(hours=9))
    assert format_utc(datetime(2026, 12, 1, 0, 0, 0, tzinfo=kst)) == "2026-11-30T15:00:00Z"
    assert (
        format_utc(datetime(2026, 11, 28, 1, 2, 3, 456, tzinfo=UTC))
        == "2026-11-28T01:02:03.000456Z"
    )
    with pytest.raises(ValueError):
        format_utc(datetime(2026, 12, 1))
