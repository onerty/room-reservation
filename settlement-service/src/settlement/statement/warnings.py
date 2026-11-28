"""확정 전 대사 경고 (BR8, 사람 결정 Q1, reliability-design 3·6절).

관련 경고: 그 정산서의 숙소·호스트로 판단되는 미해결 격리 사건, 그 숙소의 미해결 귀속 확인 건.
전역 경고: 빈틈, 날짜별 불일치, 숙소를 판단할 수 없는 건, 수집 설정 없음.
경고에는 유형·건수·ID만 담고 사건 본문은 담지 않습니다(NFR6.30).
"""

from __future__ import annotations

from collections import defaultdict
from dataclasses import dataclass, field
from typing import Any

from sqlalchemy import select
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Session

from settlement.source_ingestion.models import (
    AttributionReview,
    QuarantinedEvent,
    SourceTransaction,
)
from settlement.source_ingestion.reconciliation import reconcile
from settlement.source_ingestion.settings import IngestionSettings
from settlement.statement.models import SettlementStatement

MAX_IDS = 20
RELATED = "RELATED"
GLOBAL = "GLOBAL"


class WarningsUnavailable(Exception):
    """대사 결과를 읽지 못했습니다. 확정하지 않습니다(503)."""


@dataclass
class Warnings:
    related: list[dict[str, Any]] = field(default_factory=list)
    global_: list[dict[str, Any]] = field(default_factory=list)

    def all(self) -> list[dict[str, Any]]:
        return [*self.related, *self.global_]

    def summary(self) -> dict[str, Any]:
        return {
            "related": {item["type"]: item["count"] for item in self.related},
            "global": {item["type"]: item["count"] for item in self.global_},
        }


def _item(kind: str, scope: str, ids: list[Any]) -> dict[str, Any]:
    return {"type": kind, "scope": scope, "count": len(ids), "ids": [str(i) for i in ids[:MAX_IDS]]}


def _positive_int(value: Any) -> int | None:
    if isinstance(value, int) and not isinstance(value, bool) and value > 0:
        return value
    return None


def _owner_of_event(session: Session, event: QuarantinedEvent) -> tuple[int | None, int | None]:
    payload = event.payload if isinstance(event.payload, dict) else {}
    accommodation = _positive_int(payload.get("accommodationId"))
    host = _positive_int(payload.get("hostId"))
    if accommodation is None and event.reservation_id is not None:
        found = session.execute(
            select(SourceTransaction.accommodation_id, SourceTransaction.host_id).where(
                SourceTransaction.reservation_id == event.reservation_id
            )
        ).first()
        if found is not None:
            accommodation, host = int(found[0]), int(found[1])
    return accommodation, host


def build(
    session: Session, statement: SettlementStatement, ingestion: IngestionSettings | None
) -> Warnings:
    result = Warnings()
    try:
        _global_from_reconciliation(session, ingestion, result)
        _from_quarantine(session, statement, result)
        _from_reviews(session, statement, result)
    except SQLAlchemyError as error:
        raise WarningsUnavailable() from error
    return result


def _global_from_reconciliation(
    session: Session, ingestion: IngestionSettings | None, result: Warnings
) -> None:
    if ingestion is None:
        result.global_.append(
            {"type": "INGESTION_NOT_CONFIGURED", "scope": GLOBAL, "count": 1, "ids": []}
        )
        return
    data = reconcile(session, ingestion)
    unprocessed = data["categories"]["unprocessed"]
    for key, kind in (("pendingGaps", "PENDING_GAP"), ("expiredGaps", "EXPIRED_GAP")):
        if unprocessed[key]:
            result.global_.append(
                {"type": kind, "scope": GLOBAL, "count": int(unprocessed[key]), "ids": []}
            )
    if data["mismatches"]:
        keys = [f"{m['date']}:{m['type']}" for m in data["mismatches"]]
        result.global_.append(_item("RECONCILIATION_MISMATCH", GLOBAL, keys))


def _from_quarantine(session: Session, statement: SettlementStatement, result: Warnings) -> None:
    related: dict[str, list[str]] = defaultdict(list)
    unknown: dict[str, list[str]] = defaultdict(list)
    events = session.scalars(
        select(QuarantinedEvent)
        .where(QuarantinedEvent.status == "OPEN")
        .order_by(QuarantinedEvent.sequence)
    )
    for event in events:
        accommodation, host = _owner_of_event(session, event)
        kind = f"QUARANTINED_{event.kind}"
        if accommodation is None:
            unknown[kind].append(event.event_id)
        elif accommodation == statement.accommodation_id and host in (None, statement.host_id):
            related[kind].append(event.event_id)
    for kind, ids in related.items():
        result.related.append(_item(kind, RELATED, ids))
    for kind, ids in unknown.items():
        result.global_.append(_item(kind, GLOBAL, ids))


def _from_reviews(session: Session, statement: SettlementStatement, result: Warnings) -> None:
    related: list[int] = []
    unknown: list[int] = []
    for review in session.scalars(
        select(AttributionReview).where(AttributionReview.status == "OPEN")
    ):
        proposed = review.proposed if isinstance(review.proposed, dict) else {}
        attribution = proposed.get("attribution")
        attribution = attribution if isinstance(attribution, dict) else {}
        accommodation = _positive_int(attribution.get("accommodationId"))
        if accommodation is None:
            unknown.append(review.id)
        elif accommodation == statement.accommodation_id:
            related.append(review.id)
    if related:
        result.related.append(_item("ATTRIBUTION_REVIEW", RELATED, related))
    if unknown:
        result.global_.append(_item("ATTRIBUTION_REVIEW", GLOBAL, unknown))
