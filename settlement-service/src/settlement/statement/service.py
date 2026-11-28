"""정산서 관리자 처리와 다른 단위용 함수 (BR4, BR6.2, BR8.3, BR10, ADR-014).

모든 변경은 READ COMMITTED 세션에서 첫 SQL로 정산서 행을 잠근 뒤 판단합니다.
"""

from __future__ import annotations

import logging
from dataclasses import dataclass
from datetime import date
from typing import Any

from sqlalchemy.orm import Session

from settlement.db import db_utc_now
from settlement.source_ingestion.settings import IngestionSettings
from settlement.statement import calculation, warnings
from settlement.statement.aggregate import (
    Actor,
    add_history,
    attach,
    bump,
    existing_adjustment,
    lock_statement,
    recompute_totals,
    stale_reasons,
)
from settlement.statement.models import (
    DRAFT,
    PAYOUT_PENDING,
    RECOVERY_PENDING,
    UNPROCESSED,
    PayoutRecord,
    SettlementAdjustment,
    SettlementStatement,
)

logger = logging.getLogger("settlement.statement")


class StatementError(Exception):
    def __init__(
        self, status: int, code: str, message: str, details: dict[str, Any] | None = None
    ) -> None:
        super().__init__(code)
        self.status = status
        self.code = code
        self.message = message
        self.details = details


class StatementAlreadyProcessed(StatementError):
    def __init__(self) -> None:
        super().__init__(409, "STATEMENT_ALREADY_PROCESSED", "이미 지급·회수가 끝난 정산서입니다")


NOT_FOUND = StatementError(404, "NOT_FOUND", "정산서가 없습니다")


def _not_found() -> StatementError:
    return StatementError(NOT_FOUND.status, NOT_FOUND.code, NOT_FOUND.message)


def _lock_for_request(
    session: Session, statement_id: int, expected_version: int
) -> SettlementStatement:
    statement = lock_statement(session, statement_id)
    if statement is None:
        raise _not_found()
    if statement.version != expected_version:
        raise StatementError(
            409, "STATEMENT_VERSION_CONFLICT", "정산서가 바뀌었습니다. 다시 조회한 뒤 요청하세요"
        )
    return statement


def confirm(
    session: Session,
    statement_id: int,
    *,
    expected_version: int,
    actor: Actor,
    override_reason: str | None,
    ingestion: IngestionSettings | None,
) -> SettlementStatement:
    statement = _lock_for_request(session, statement_id, expected_version)
    if statement.status != DRAFT:
        raise StatementError(409, "INVALID_STATUS", "초안만 확정할 수 있습니다")
    stale = stale_reasons(session, statement)
    if stale:
        raise StatementError(
            409,
            "STATEMENT_STALE",
            "초안이 최신이 아닙니다. 다시 생성한 뒤 확정하세요",
            {"reasons": stale},
        )
    try:
        found = warnings.build(session, statement, ingestion)
    except warnings.WarningsUnavailable:
        raise StatementError(
            503, "RECONCILIATION_UNAVAILABLE", "대사 결과를 읽지 못해 확정하지 않았습니다"
        ) from None
    if found.related and not override_reason:
        raise StatementError(
            409,
            "RECONCILIATION_WARNING",
            "이 정산서와 관련된 대사 경고가 있습니다. 사유를 넣어야 확정할 수 있습니다",
            {"reconciliationWarnings": found.all()},
        )
    now = db_utc_now(session)
    recompute_totals(session, statement)
    new_status = calculation.status_for(statement.total_amount)
    statement.status = new_status
    statement.confirmed_at = now
    statement.confirmed_by = actor.id[:64]
    statement.confirm_override_reason = override_reason if found.related else None
    add_history(
        session,
        statement,
        DRAFT,
        new_status,
        actor,
        "CONFIRMED",
        now,
        reason=override_reason if found.related else None,
        warnings=found.summary(),
    )
    bump(statement, now)
    session.flush()
    logger.info("statement.admin action=confirm target=%s result=%s", statement.id, new_status)
    return statement


def record_payout(
    session: Session,
    statement_id: int,
    *,
    expected_version: int,
    record_type: str,
    memo: str | None,
    actor: Actor,
) -> PayoutRecord:
    statement = _lock_for_request(session, statement_id, expected_version)
    required = {"PAID": PAYOUT_PENDING, "RECOVERED": RECOVERY_PENDING}[record_type]
    if statement.status != required:
        raise StatementError(409, "INVALID_STATUS", "지금 상태에서는 이 기록을 남길 수 없습니다")
    now = db_utc_now(session)
    record = PayoutRecord(
        statement_id=statement.id,
        record_type=record_type,
        processed_amount=statement.total_amount,
        recorded_at=now,
        recorded_by=actor.id[:64],
        memo=memo,
    )
    session.add(record)
    previous = statement.status
    statement.status = record_type  # PAID 또는 RECOVERED
    add_history(session, statement, previous, record_type, actor, record_type, now)
    bump(statement, now)
    session.flush()
    logger.info("statement.admin action=payout target=%s result=%s", statement.id, record_type)
    return record


# ---------- U11이 부르는 함수 (계약 C9, BR10) ----------


def add_adjustment(
    session: Session,
    statement_id: int,
    *,
    source_type: str,
    source_id: str,
    amount: int,
    reason: str,
    actor: Actor,
) -> SettlementAdjustment:
    """이의 승인 조정을 처리 전 정산서에 붙입니다. 같은 원인 키면 기존 조정을 돌려줍니다.

    호출한 쪽 세션의 트랜잭션 안에서 실행합니다.
    그 트랜잭션에서 정산서를 처음 읽는 쿼리가 이 함수의 잠금 읽기여야 합니다
    (READ COMMITTED 세션 권장, scalability-design 4절).
    """
    if source_type != "DISPUTE":
        raise ValueError("다른 단위는 DISPUTE 조정만 붙입니다")
    if not isinstance(amount, int) or isinstance(amount, bool):
        raise TypeError("금액은 정수여야 합니다")
    statement = lock_statement(session, statement_id)
    if statement is None:
        raise _not_found()
    existing = existing_adjustment(session, source_type, source_id)
    if existing is not None:
        return existing
    if statement.status in ("PAID", "RECOVERED"):
        raise StatementAlreadyProcessed()
    if statement.status not in UNPROCESSED:
        raise StatementError(409, "INVALID_STATUS", "확정된 정산서에만 이의 조정을 붙입니다")
    now = db_utc_now(session)
    return attach(
        session,
        statement,
        adjustment_type="DISPUTE",
        source_type=source_type,
        source_id=source_id,
        amount=amount,
        reason=reason,
        actor=actor,
        now=now,
    )


@dataclass(frozen=True)
class StatementState:
    id: int
    accommodation_id: int
    host_id: int
    target_month: date
    status: str
    total_amount: int
    version: int


def get_statement_state(session: Session, statement_id: int) -> StatementState | None:
    statement = session.get(SettlementStatement, statement_id, populate_existing=True)
    if statement is None:
        return None
    return StatementState(
        id=statement.id,
        accommodation_id=statement.accommodation_id,
        host_id=statement.host_id,
        target_month=statement.target_month,
        status=statement.status,
        total_amount=statement.total_amount,
        version=statement.version,
    )
