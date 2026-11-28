"""대사 (rules.md BR9, 계약 1.1절 대사 표, NFR7.34, NFR7.38).

네 범주(정상 수집, 초기 반영, 확인 대기, 미처리)의 원천 쪽·정산 쪽 건수와 불일치 목록을 만듭니다.
날짜는 양쪽 모두 UTC 시각 + 9시간의 날짜(KST, 서머타임 없음)입니다.
기간 매개변수(KST 날짜)는 zoneinfo로 UTC 범위로 바꿉니다.
기존 표는 대사에만 읽고 정산 계산에는 쓰지 않습니다(ADR-002, ADR-003).
"""

from __future__ import annotations

from datetime import UTC, date, datetime, time, timedelta
from typing import Any
from zoneinfo import ZoneInfo

from sqlalchemy import func, select, text
from sqlalchemy.orm import Session

from settlement.source_ingestion.models import (
    AttributionReview,
    IngestionState,
    OutboxGap,
    QuarantinedEvent,
    SourceTransaction,
)
from settlement.source_ingestion.settings import IngestionSettings
from settlement.source_ingestion.source import SourceReader

KST = ZoneInfo("Asia/Seoul")
EARLIEST = datetime(1970, 1, 1, tzinfo=UTC)
LATEST = datetime(9999, 1, 1, tzinfo=UTC)

_SETTLEMENT_BY_DAY = {
    "payments": (
        "SELECT DATE(p.occurred_at + INTERVAL 9 HOUR) AS day, COUNT(*) FROM source_transaction s "
        "JOIN processed_event p ON p.event_id = s.source_event_id "
        "WHERE s.origin = 'EVENT' AND p.occurred_at >= :since AND p.occurred_at < :until GROUP BY day"
    ),
    "refunds": (
        "SELECT DATE(p.occurred_at + INTERVAL 9 HOUR) AS day, COUNT(*) FROM source_refund r "
        "JOIN processed_event p ON p.event_id = r.source_event_id "
        "WHERE p.occurred_at >= :since AND p.occurred_at < :until GROUP BY day"
    ),
    "expiries": (
        "SELECT DATE(occurred_at + INTERVAL 9 HOUR) AS day, COUNT(*) FROM unpaid_expiry "
        "WHERE occurred_at >= :since AND occurred_at < :until GROUP BY day"
    ),
}
_SOURCE_BY_DAY = {
    "payments": "source_payments_by_day",
    "refunds": "source_refunds_by_day",
    "expiries": "source_expiries_by_day",
}


def kst_day_start(day: date) -> datetime:
    """KST 날짜 D의 시작 시각(UTC). 기간은 [시작 포함, 종료 미포함)입니다(ADR-015)."""
    return datetime.combine(day, time.min, tzinfo=KST).astimezone(UTC)


def _range(
    settings: IngestionSettings, start: date | None, end: date | None
) -> tuple[datetime, datetime]:
    since = kst_day_start(start) if start else EARLIEST
    if settings.operation_started_at is not None:
        since = max(since, settings.operation_started_at.astimezone(UTC))
    until = kst_day_start(end + timedelta(days=1)) if end else LATEST
    return since, until


def _naive(value: datetime) -> datetime:
    return value.astimezone(UTC).replace(tzinfo=None)


def _iso(value: date | datetime | None) -> str | None:
    if value is None:
        return None
    if isinstance(value, datetime):
        return value.astimezone(UTC).isoformat().replace("+00:00", "Z")
    return value.isoformat()


def reconcile(
    session: Session,
    settings: IngestionSettings,
    start: date | None = None,
    end: date | None = None,
) -> dict[str, Any]:
    since, until = _range(settings, start, end)
    reader = SourceReader(session, settings.source_schema)
    daily: dict[str, dict[str, dict[str, int]]] = {}
    mismatches: list[dict[str, Any]] = []
    for kind, sql in _SETTLEMENT_BY_DAY.items():
        settled = {
            row[0]: int(row[1])
            for row in session.execute(text(sql), {"since": _naive(since), "until": _naive(until)})
        }
        source = reader.counts_by_day(_SOURCE_BY_DAY[kind], since, until)
        days = sorted(set(settled) | set(source))
        daily[kind] = {
            day.isoformat(): {"source": source.get(day, 0), "settlement": settled.get(day, 0)}
            for day in days
        }
        mismatches.extend(
            {
                "date": day.isoformat(),
                "type": kind,
                "source": source.get(day, 0),
                "settlement": settled.get(day, 0),
            }
            for day in days
            if source.get(day, 0) != settled.get(day, 0)
        )

    backfill_transactions = session.scalar(
        select(func.count())
        .select_from(SourceTransaction)
        .where(SourceTransaction.origin == "BACKFILL")
    )
    reviews_total = session.scalar(select(func.count()).select_from(AttributionReview))
    reviews_open = session.scalar(
        select(func.count())
        .select_from(AttributionReview)
        .where(AttributionReview.status == "OPEN")
    )
    started = settings.operation_started_at
    backfill_source = None
    if started is not None:
        first_day = started.astimezone(KST).date().replace(day=1)  # 운영 시작 월(KST)의 첫날
        backfill_source = reader.backfill_targets(started, first_day)

    gap_counts = dict(
        session.execute(
            select(OutboxGap.status, func.count())
            .where(OutboxGap.status.in_(("PENDING", "EXPIRED")))
            .group_by(OutboxGap.status)
        ).all()
    )
    open_counts = dict(
        session.execute(
            select(QuarantinedEvent.kind, func.count())
            .where(QuarantinedEvent.status == "OPEN")
            .group_by(QuarantinedEvent.kind)
        ).all()
    )
    state = session.get(IngestionState, 1)
    return {
        "ingestion": {
            "committedPosition": state.committed_position if state else 0,
            "scannedPosition": state.scanned_position if state else 0,
            "lastRunAt": _iso(state.last_run_at) if state else None,
        },
        "period": {
            "since": _iso(since if since != EARLIEST else None),
            "until": _iso(until if until != LATEST else None),
        },
        "categories": {
            "normal": daily,
            "backfill": {
                "source": backfill_source,
                "settlement": int(backfill_transactions or 0) + int(reviews_total or 0),
            },
            "needsReview": {
                "source": int(reviews_total or 0),
                "settlement": int(reviews_open or 0),
            },
            "unprocessed": {
                "pendingGaps": int(gap_counts.get("PENDING", 0)),
                "expiredGaps": int(gap_counts.get("EXPIRED", 0)),
                "malformed": int(open_counts.get("MALFORMED", 0)),
                "conflict": int(open_counts.get("CONFLICT", 0)),
                "held": int(open_counts.get("HELD", 0)),
            },
        },
        "mismatches": mismatches,
    }
