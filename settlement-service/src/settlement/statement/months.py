"""KST 달력 계산 (ADR-015, BR3.1, BR3.5, BR9.1). 저장 시각은 UTC입니다."""

from __future__ import annotations

from datetime import UTC, date, datetime, time
from zoneinfo import ZoneInfo

KST = ZoneInfo("Asia/Seoul")
PAYOUT_DAY = 10


def month_start(day: date) -> date:
    return day.replace(day=1)


def next_month(first: date) -> date:
    return date(first.year + (first.month == 12), first.month % 12 + 1, 1)


def payout_due_date(target_month: date) -> date:
    """대상 월 다음 달 10일(FR17.4)."""
    return next_month(month_start(target_month)).replace(day=PAYOUT_DAY)


def kst_date(instant: datetime) -> date:
    if instant.tzinfo is None:
        raise ValueError("시간대 없는 시각입니다")
    return instant.astimezone(KST).date()


def kst_month_utc_range(target_month: date) -> tuple[datetime, datetime]:
    """KST 월 [1일 0시, 다음 달 1일 0시)를 UTC로 바꾼 범위."""
    first = month_start(target_month)
    since = datetime.combine(first, time.min, tzinfo=KST).astimezone(UTC)
    until = datetime.combine(next_month(first), time.min, tzinfo=KST).astimezone(UTC)
    return since, until


def is_completed(target_month: date, now: datetime) -> bool:
    """지금(KST) 기준으로 그 달이 끝났는지."""
    return month_start(target_month) < month_start(kst_date(now))


def is_overdue(payout_due: date, now: datetime) -> bool:
    """지급 예정일(KST) 0시가 지났는지(BR9.1)."""
    return kst_date(now) >= payout_due


def operation_start_month(operation_started_at: datetime | None) -> date | None:
    if operation_started_at is None:
        return None
    return month_start(kst_date(operation_started_at))


def parse_month(text: str) -> date:
    """'YYYY-MM' 형식만 받습니다."""
    if len(text) != 7 or text[4] != "-" or not (text[:4].isdigit() and text[5:].isdigit()):
        raise ValueError("대상 월은 YYYY-MM 형식이어야 합니다")
    year, month = int(text[:4]), int(text[5:])
    if not 1 <= month <= 12 or year < 2000:
        raise ValueError("대상 월은 YYYY-MM 형식이어야 합니다")
    return date(year, month, 1)


def format_month(first: date) -> str:
    return f"{first.year:04d}-{first.month:02d}"


def months_between(start: date, end_inclusive: date) -> list[date]:
    months: list[date] = []
    current = month_start(start)
    last = month_start(end_inclusive)
    while current <= last:
        months.append(current)
        current = next_month(current)
    return months
