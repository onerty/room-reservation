"""기존 스키마 읽기 전용 질의 (ADR-002, NFR6.22, NFR6.23, security-design 3절).

- 기존 스키마로 가는 문장은 이 모듈의 레지스트리(`STATEMENTS`)에만 둡니다. 모두 잠금 없는 SELECT입니다.
- 스키마 이름은 검증된 식별자만 백틱으로 감싸 넣고, 값은 모두 바인드 변수입니다.
- `install_source_guard`는 실행 시점에 기존 스키마 대상의 SELECT가 아닌 문장·잠금 구문을 막습니다.
"""

from __future__ import annotations

import re
from collections.abc import Iterable, Sequence
from dataclasses import dataclass
from datetime import UTC, date, datetime
from typing import Any

from sqlalchemy import bindparam, event, text
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session

from settlement.source_ingestion.settings import validate_schema_name

CHUNK = 500

# 이름 → SQL 틀. `{s}`는 백틱으로 감싼 기존 스키마 이름입니다.
STATEMENTS: dict[str, str] = {
    "outbox_after": (
        "SELECT sequence, event_id, event_type, schema_version, aggregate_type, aggregate_id, "
        "occurred_at, payload FROM {s}.`settlement_event` WHERE sequence > :after "
        "ORDER BY sequence LIMIT :limit"
    ),
    "outbox_by_sequences": (
        "SELECT sequence, event_id, event_type, schema_version, aggregate_type, aggregate_id, "
        "occurred_at, payload FROM {s}.`settlement_event` WHERE sequence IN :sequences "
        "ORDER BY sequence"
    ),
    "outbox_by_sequence": (
        "SELECT sequence, event_id, event_type, schema_version, aggregate_type, aggregate_id, "
        "occurred_at, payload FROM {s}.`settlement_event` WHERE sequence = :sequence"
    ),
    "source_payments_by_day": (
        "SELECT DATE(paid_at + INTERVAL 9 HOUR) AS day, COUNT(*) AS n FROM {s}.`payment` "
        "WHERE status IN ('COMPLETED', 'CANCELED') AND paid_at IS NOT NULL "
        "AND paid_at >= :since AND paid_at < :until GROUP BY day"
    ),
    "source_refunds_by_day": (
        "SELECT DATE(canceled_at + INTERVAL 9 HOUR) AS day, COUNT(*) AS n FROM {s}.`payment_cancel` "
        "WHERE canceled_at IS NOT NULL AND canceled_at >= :since AND canceled_at < :until GROUP BY day"
    ),
    "source_expiries_by_day": (
        "SELECT DATE(updated_at + INTERVAL 9 HOUR) AS day, COUNT(*) AS n FROM {s}.`reservation` "
        "WHERE cancel_type = 'UNPAID_EXPIRED' AND updated_at IS NOT NULL "
        "AND updated_at >= :since AND updated_at < :until GROUP BY day"
    ),
    "source_backfill_targets": (
        "SELECT COUNT(*) FROM {s}.`reservation` r JOIN {s}.`payment` p ON p.reservation_id = r.id "
        "WHERE p.status IN ('COMPLETED', 'CANCELED') AND p.paid_at IS NOT NULL "
        "AND p.paid_at < :started_at AND r.check_out >= :first_day "
        # 결제 완료 사건이 있는 결제는 평상시 경로로 들어오므로 초기 반영 대상이 아닙니다(U7 BR6.1).
        "AND NOT EXISTS (SELECT 1 FROM {s}.`settlement_event` e WHERE e.aggregate_type = 'PAYMENT' "
        "AND e.aggregate_id = p.id AND e.event_type = 'PAYMENT_COMPLETED')"
    ),
}

_LOCKING = re.compile(r"\b(FOR\s+UPDATE|FOR\s+SHARE|LOCK\s+IN\s+SHARE\s+MODE)\b", re.IGNORECASE)


class SourceWriteBlocked(RuntimeError):
    """기존 스키마로 SELECT가 아닌 문장이나 잠금 조회를 보내려 했습니다."""


def quote(schema: str) -> str:
    return f"`{validate_schema_name(schema)}`"


def render(name: str, schema: str) -> str:
    return STATEMENTS[name].format(s=quote(schema))


def is_read_only(sql: str) -> bool:
    return sql.lstrip().upper().startswith("SELECT") and not _LOCKING.search(sql)


def install_source_guard(engine: Engine, schema: str) -> None:
    """엔진에 실행 전 훅을 둡니다. 기존 스키마 이름을 가리키는 문장은 잠금 없는 SELECT여야 합니다."""
    marker = quote(schema).lower()
    bare = re.compile(rf"(?<![\w`]){re.escape(schema.lower())}\s*\.", re.IGNORECASE)

    @event.listens_for(engine, "before_cursor_execute")
    def _guard(_conn: Any, _cursor: Any, statement: str, *_args: Any) -> None:
        lowered = statement.lower()
        if (marker in lowered or bare.search(lowered)) and not is_read_only(statement):
            raise SourceWriteBlocked("기존 스키마에는 잠금 없는 SELECT만 보낼 수 있습니다")


@dataclass(frozen=True)
class OutboxRow:
    sequence: int
    event_id: str
    event_type: str
    schema_version: int
    aggregate_type: str
    aggregate_id: int
    occurred_at: datetime
    payload_text: str


def _row(values: Sequence[Any]) -> OutboxRow:
    occurred = values[6]
    if isinstance(occurred, datetime) and occurred.tzinfo is None:
        occurred = occurred.replace(tzinfo=UTC)
    payload = values[7]
    if isinstance(payload, bytes | bytearray):
        payload = payload.decode("utf-8")
    return OutboxRow(
        sequence=int(values[0]),
        event_id=str(values[1]),
        event_type=str(values[2]),
        schema_version=int(values[3]),
        aggregate_type=str(values[4]),
        aggregate_id=int(values[5]),
        occurred_at=occurred,
        payload_text=str(payload),
    )


class SourceReader:
    """수집 트랜잭션과 같은 세션(연결)에서 기존 스키마를 읽습니다."""

    def __init__(self, session: Session, schema: str) -> None:
        self._session = session
        self._schema = validate_schema_name(schema)

    def _sql(self, name: str) -> Any:
        return text(render(name, self._schema))

    def outbox_after(self, after: int, limit: int) -> list[OutboxRow]:
        rows = self._session.execute(self._sql("outbox_after"), {"after": after, "limit": limit})
        return [_row(row) for row in rows]

    def outbox_by_sequences(self, sequences: Iterable[int]) -> list[OutboxRow]:
        wanted = sorted(set(sequences))
        found: list[OutboxRow] = []
        statement = self._sql("outbox_by_sequences").bindparams(
            bindparam("sequences", expanding=True)
        )
        for start in range(0, len(wanted), CHUNK):
            chunk = wanted[start : start + CHUNK]
            found.extend(
                _row(row) for row in self._session.execute(statement, {"sequences": chunk})
            )
        return found

    def outbox_by_sequence(self, sequence: int) -> OutboxRow | None:
        row = self._session.execute(self._sql("outbox_by_sequence"), {"sequence": sequence}).first()
        return None if row is None else _row(row)

    def counts_by_day(self, name: str, since: datetime, until: datetime) -> dict[date, int]:
        rows = self._session.execute(
            self._sql(name),
            {
                "since": since.astimezone(UTC).replace(tzinfo=None),
                "until": until.astimezone(UTC).replace(tzinfo=None),
            },
        )
        return {row[0]: int(row[1]) for row in rows}

    def backfill_targets(self, started_at: datetime, first_day: date) -> int:
        value = self._session.execute(
            self._sql("source_backfill_targets"),
            {"started_at": started_at.astimezone(UTC).replace(tzinfo=None), "first_day": first_day},
        ).scalar_one()
        return int(value)
