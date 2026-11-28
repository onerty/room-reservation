"""정산서 조회 본문 (BR7, BR9.1, 계약 StatementDetail + 추가 필드)."""

from __future__ import annotations

from collections import defaultdict
from datetime import date, datetime
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session

from settlement.source_ingestion.models import SourceRefund
from settlement.statement import calculation, months
from settlement.statement.models import (
    DRAFT,
    PayoutRecord,
    RefundReflection,
    SettlementAdjustment,
    SettlementLineItem,
    SettlementStatement,
    StatementStatusHistory,
)


def iso(value: datetime | date | None) -> str | None:
    if value is None:
        return None
    if isinstance(value, datetime):
        return value.isoformat().replace("+00:00", "Z")
    return value.isoformat()


def is_overdue(statement: SettlementStatement, now: datetime) -> bool:
    return statement.status == DRAFT and months.is_overdue(statement.payout_due_date, now)


def summary(statement: SettlementStatement, now: datetime, *, admin: bool) -> dict[str, Any]:
    body: dict[str, Any] = {
        "id": statement.id,
        "accommodationId": statement.accommodation_id,
        "hostId": statement.host_id,
        "targetMonth": months.format_month(statement.target_month),
        "status": statement.status,
        "lineTotal": statement.line_total,
        "adjustmentTotal": statement.adjustment_total,
        "totalAmount": statement.total_amount,
        "payoutDueDate": iso(statement.payout_due_date),
        "version": statement.version,
    }
    if admin:
        body["overdue"] = is_overdue(statement, now)
    return body


def _line_items(session: Session, statement_id: int) -> list[dict[str, Any]]:
    lines = list(
        session.scalars(
            select(SettlementLineItem)
            .where(SettlementLineItem.statement_id == statement_id)
            .order_by(SettlementLineItem.check_out_date, SettlementLineItem.id)
        )
    )
    refunds: dict[int, list[dict[str, Any]]] = defaultdict(list)
    if lines:
        rows = session.execute(
            select(
                RefundReflection.line_item_id,
                SourceRefund.refund_id,
                SourceRefund.refund_amount,
                SourceRefund.canceled_at,
            )
            .join(SourceRefund, SourceRefund.id == RefundReflection.source_refund_id)
            .where(RefundReflection.line_item_id.in_([line.id for line in lines]))
            .order_by(SourceRefund.id)
        )
        for line_id, refund_id, amount, canceled_at in rows:
            refunds[line_id].append(
                {"refundId": refund_id, "amount": amount, "canceledAt": iso(canceled_at)}
            )
    return [
        {
            "sourceTransactionId": line.source_transaction_id,
            "reservationId": line.reservation_id,
            "paymentId": line.payment_id,
            "checkOutDate": iso(line.check_out_date),
            "paidAmount": line.paid_amount,
            "refundAmountTotal": line.refund_amount_total,
            "refunds": {
                "backfilledRefundAmount": line.backfilled_refund_amount,
                "sourceRefunds": refunds[line.id],
            },
            "appliedRate": calculation.rate_text(line.applied_rate_basis_points),
            "appliedRateVersionId": line.applied_rate_version_id,
            "commission": line.commission,
            "payoutAmount": line.payout_amount,
        }
        for line in lines
    ]


def _adjustments(session: Session, statement_id: int, *, admin: bool) -> list[dict[str, Any]]:
    rows = [
        {
            "id": adjustment.id,
            "adjustmentType": adjustment.adjustment_type,
            "sourceType": adjustment.source_type,
            "sourceId": adjustment.source_id,
            "sourceTransactionId": adjustment.source_transaction_id,
            "amount": adjustment.amount,
            "previousPayoutAmount": adjustment.previous_payout_amount,
            "recalculatedPayoutAmount": adjustment.recalculated_payout_amount,
            "originStatementId": adjustment.origin_statement_id,
            "reason": adjustment.reason,
            "createdAt": iso(adjustment.created_at),
            "createdBy": adjustment.created_by,
        }
        for adjustment in session.scalars(
            select(SettlementAdjustment)
            .where(SettlementAdjustment.statement_id == statement_id)
            .order_by(SettlementAdjustment.id)
        )
    ]
    if not admin:  # 호스트에게는 작성자(관리자 식별자)를 보이지 않습니다(BR7.3, 코드 리뷰 1차).
        for row in rows:
            row.pop("createdBy")
    return rows


def detail(
    session: Session,
    statement: SettlementStatement,
    now: datetime,
    *,
    admin: bool,
    warnings: list[dict[str, Any]] | None = None,
    warnings_error: bool = False,
) -> dict[str, Any]:
    body = summary(statement, now, admin=admin)
    body["lineItems"] = _line_items(session, statement.id)
    body["adjustments"] = _adjustments(session, statement.id, admin=admin)
    if admin:
        body["confirmedAt"] = iso(statement.confirmed_at)
        body["confirmedBy"] = statement.confirmed_by
        body["confirmOverrideReason"] = statement.confirm_override_reason
        body["reconciliationWarnings"] = warnings
        body["reconciliationError"] = warnings_error
        body["statusHistory"] = [
            {
                "fromStatus": item.from_status,
                "toStatus": item.to_status,
                "totalAmountAtChange": item.total_amount_at_change,
                "actorType": item.actor_type,
                "actorId": item.actor_id,
                "cause": item.cause,
                "reason": item.reason,
                "warnings": item.warnings,
                "changedAt": iso(item.changed_at),
            }
            for item in session.scalars(
                select(StatementStatusHistory)
                .where(StatementStatusHistory.statement_id == statement.id)
                .order_by(StatementStatusHistory.id)
            )
        ]
        record = session.scalars(
            select(PayoutRecord).where(PayoutRecord.statement_id == statement.id)
        ).first()
        body["payoutRecord"] = (
            None
            if record is None
            else {
                "recordType": record.record_type,
                "processedAmount": record.processed_amount,
                "recordedAt": iso(record.recorded_at),
                "recordedBy": record.recorded_by,
                "memo": record.memo,
            }
        )
    return body
