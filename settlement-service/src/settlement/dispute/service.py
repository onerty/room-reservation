"""이의 제기·결정·목록 (BR1~BR4, functional-spec 3절).

- 호출한 쪽이 U10 정산서 세션 팩토리(READ COMMITTED)로 연 트랜잭션 안에서 실행합니다.
- 이의 제기는 정산서 행만 잠그고, 결정은 이의 행 → (승인이면) 정산서 행 순서로 잠급니다(BR3.1).
- 오류는 U10 `StatementError` 형식(상태 코드·코드·메시지)입니다. `log_reason`은 거부 로그의 분류입니다.
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import date, datetime

from sqlalchemy import select
from sqlalchemy.orm import Session

from settlement.db import db_utc_now
from settlement.dispute.models import (
    APPROVED,
    REJECTED,
    SUBMITTED,
    DisputeStatusHistory,
    SettlementDispute,
)
from settlement.statement.aggregate import Actor, lock_statement
from settlement.statement.models import DRAFT, PROCESSED, SettlementStatement
from settlement.statement.service import StatementAlreadyProcessed, StatementError, add_adjustment

APPROVE = "APPROVE"
REJECT = "REJECT"
LIST_LIMIT_MAX = 200


class DisputeRefused(StatementError):
    """이의 요청 거부. U10 `StatementError`와 같은 응답 형식에 로그 분류를 더합니다."""

    def __init__(self, status: int, code: str, message: str, log_reason: str) -> None:
        super().__init__(status, code, message)
        self.log_reason = log_reason


def _statement_not_found() -> DisputeRefused:
    return DisputeRefused(404, "NOT_FOUND", "정산서가 없습니다", "not_found")


def _dispute_not_found() -> DisputeRefused:
    return DisputeRefused(404, "NOT_FOUND", "이의가 없습니다", "not_found")


def _history(
    session: Session,
    dispute: SettlementDispute,
    from_status: str | None,
    to_status: str,
    actor_type: str,
    actor_id: str,
    reason: str | None,
    now: datetime,
) -> DisputeStatusHistory:
    row = DisputeStatusHistory(
        dispute_id=dispute.id,
        from_status=from_status,
        to_status=to_status,
        actor_type=actor_type,
        actor_id=actor_id[:64],
        reason=reason,
        changed_at=now,
    )
    session.add(row)
    return row


def lock_dispute(session: Session, dispute_id: int) -> SettlementDispute | None:
    return session.scalars(
        select(SettlementDispute)
        .where(SettlementDispute.id == dispute_id)
        .with_for_update()
        .execution_options(populate_existing=True)
    ).first()


def open_dispute(session: Session, statement_id: int) -> SettlementDispute | None:
    return session.scalars(
        select(SettlementDispute)
        .where(
            SettlementDispute.statement_id == statement_id, SettlementDispute.status == SUBMITTED
        )
        .limit(1)
    ).first()


def submit(session: Session, statement_id: int, host_id: int, content: str) -> SettlementDispute:
    """호스트 이의 제기 (BR1.1~BR1.5). 첫 SQL로 정산서 행을 잠급니다."""
    statement = lock_statement(session, statement_id)
    if statement is None or statement.host_id != host_id or statement.status == DRAFT:
        raise _statement_not_found()
    if statement.status in PROCESSED:
        raise DisputeRefused(
            409,
            "DISPUTE_NOT_ALLOWED",
            "지급·회수가 끝난 정산서에는 이의를 낼 수 없습니다",
            "not_allowed",
        )
    if open_dispute(session, statement.id) is not None:
        raise DisputeRefused(
            409, "DISPUTE_ALREADY_OPEN", "이 정산서에 처리 중인 이의가 있습니다", "already_open"
        )
    now = db_utc_now(session)
    dispute = SettlementDispute(
        statement_id=statement.id,
        host_id=host_id,
        content=content,
        status=SUBMITTED,
        submitted_at=now,
    )
    session.add(dispute)
    session.flush()
    _history(session, dispute, None, SUBMITTED, "HOST", str(host_id), None, now)
    session.flush()
    return dispute


def decide(
    session: Session,
    dispute_id: int,
    *,
    decision: str,
    reason: str,
    amount: int | None,
    actor: Actor,
) -> SettlementDispute:
    """관리자 승인·반려 (BR2.1~BR2.6). 첫 SQL로 이의 행을 잠급니다."""
    if decision not in (APPROVE, REJECT):
        raise ValueError("decision은 APPROVE 또는 REJECT입니다")
    dispute = lock_dispute(session, dispute_id)
    if dispute is None:
        raise _dispute_not_found()
    if dispute.status != SUBMITTED:
        raise DisputeRefused(
            409, "DISPUTE_ALREADY_DECIDED", "이미 결정된 이의입니다", "already_decided"
        )
    now = db_utc_now(session)
    if decision == APPROVE:
        if amount is None or amount == 0:
            raise ValueError("승인에는 0이 아닌 금액이 필요합니다")
        try:
            adjustment = add_adjustment(
                session,
                dispute.statement_id,
                source_type="DISPUTE",
                source_id=str(dispute.id),
                amount=amount,
                reason=reason,
                actor=actor,
            )
        except StatementAlreadyProcessed as error:
            raise DisputeRefused(
                error.status, error.code, error.message, "already_processed"
            ) from None
        dispute.status = APPROVED
        dispute.adjustment_amount = amount
        dispute.adjustment_id = adjustment.id
    else:
        if amount is not None:
            raise ValueError("반려에는 금액이 없어야 합니다")
        dispute.status = REJECTED
    dispute.decision_reason = reason
    dispute.decided_at = now
    dispute.decided_by = actor.id[:64]
    _history(session, dispute, SUBMITTED, dispute.status, actor.type, actor.id, reason, now)
    session.flush()
    return dispute


@dataclass(frozen=True)
class DisputeRow:
    dispute: SettlementDispute
    accommodation_id: int
    target_month: date
    statement_status: str


def list_disputes(
    session: Session,
    *,
    status: str | None = None,
    statement_id: int | None = None,
    limit: int = 50,
    offset: int = 0,
) -> list[DisputeRow]:
    """관리자 목록 (BR4.1). 접수 시각·ID 순이고 정산서 정보는 같은 질의로 가져옵니다."""
    query = select(
        SettlementDispute,
        SettlementStatement.accommodation_id,
        SettlementStatement.target_month,
        SettlementStatement.status,
    ).join(SettlementStatement, SettlementStatement.id == SettlementDispute.statement_id)
    if status is not None:
        query = query.where(SettlementDispute.status == status)
    if statement_id is not None:
        query = query.where(SettlementDispute.statement_id == statement_id)
    query = (
        query.order_by(SettlementDispute.submitted_at, SettlementDispute.id)
        .limit(min(limit, LIST_LIMIT_MAX))
        .offset(offset)
    )
    return [
        DisputeRow(dispute, accommodation_id, target_month, statement_status)
        for dispute, accommodation_id, target_month, statement_status in session.execute(query)
    ]
