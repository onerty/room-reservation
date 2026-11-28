"""정합성 점검 (NFR4.1~NFR4.3, BR2.3, BR2.4, reliability-design 2·5절).

불일치 목록만 돌려주고 고치지 않습니다. 값 대신 ID와 필드 이름만 담습니다.
"""

from __future__ import annotations

from collections.abc import Sequence
from typing import Any

from sqlalchemy import String, and_, cast, func, select, text
from sqlalchemy.orm import Session

from settlement.source_ingestion.models import SourceRefund
from settlement.statement import calculation
from settlement.statement.models import (
    DRAFT,
    CarryoverAdjustment,
    RefundReflection,
    SettlementAdjustment,
    SettlementLineItem,
    SettlementStatement,
)


def check_statements(session: Session, ids: Sequence[int] | None = None) -> list[dict[str, Any]]:
    """정산서마다 점검 1~5. [{statementId, field, stored, recomputed}]."""
    query = select(SettlementStatement)
    if ids is not None:
        if not ids:
            return []
        query = query.where(SettlementStatement.id.in_(list(ids)))
    problems: list[dict[str, Any]] = []
    for statement in session.scalars(query.order_by(SettlementStatement.id)):
        lines = list(
            session.scalars(
                select(SettlementLineItem).where(SettlementLineItem.statement_id == statement.id)
            )
        )
        adjustments = int(
            session.scalar(
                select(func.coalesce(func.sum(SettlementAdjustment.amount), 0)).where(
                    SettlementAdjustment.statement_id == statement.id
                )
            )
            or 0
        )
        line_total = sum(line.payout_amount for line in lines)
        paid = sum(line.paid_amount for line in lines)
        refunded = sum(line.refund_amount_total for line in lines)
        commission = sum(line.commission for line in lines)
        checks = [
            ("lineTotal", statement.line_total, line_total),
            ("adjustmentTotal", statement.adjustment_total, adjustments),
            (
                "totalAmount",
                statement.total_amount,
                statement.line_total + statement.adjustment_total,
            ),
            ("ledger", statement.total_amount, paid - refunded - commission + adjustments),
        ]
        for line in lines:
            reflected = int(
                session.scalar(
                    select(func.coalesce(func.sum(SourceRefund.refund_amount), 0))
                    .join(RefundReflection, RefundReflection.source_refund_id == SourceRefund.id)
                    .where(RefundReflection.line_item_id == line.id)
                )
                or 0
            )
            checks.append(
                (
                    f"line:{line.id}:refundAmountTotal",
                    line.refund_amount_total,
                    line.backfilled_refund_amount + reflected,
                )
            )
        problems.extend(
            {"statementId": statement.id, "field": name, "stored": stored, "recomputed": recomputed}
            for name, stored, recomputed in checks
            if stored != recomputed
        )
    return problems


def recompute_confirmed(session: Session, ids: Sequence[int] | None = None) -> list[dict[str, Any]]:
    """확정 정산서 항목을 저장된 입력으로 다시 계산해 비교합니다(FR17.3, NFR4.2)."""
    query = (
        select(SettlementLineItem)
        .join(SettlementStatement, SettlementStatement.id == SettlementLineItem.statement_id)
        .where(SettlementStatement.status != DRAFT)
    )
    if ids is not None:
        query = query.where(SettlementStatement.id.in_(list(ids)))
    problems: list[dict[str, Any]] = []
    for line in session.scalars(query):
        bp = line.applied_rate_basis_points
        expected = (
            calculation.commission(line.paid_amount, line.refund_amount_total, bp),
            calculation.payout(line.paid_amount, line.refund_amount_total, bp),
        )
        if (line.commission, line.payout_amount) != expected:
            problems.append({"statementId": line.statement_id, "lineItemId": line.id})
    return problems


# 거래별 불변식: 항목 지급액 + 그 거래의 환불·늦은 거래 조정 합(이월 대기 포함)
#   = payout(결제, 초기 반영 합산 + 반영 기록된 원천 환불) (FR18.3, FR18.4, 코드 리뷰 1차)
TRANSACTION_PAYOUT_MISMATCH = """
SELECT COUNT(*) FROM (
  SELECT t.id,
         t.amount - r.refunded - FLOOR((t.amount - r.refunded) * t.commission_rate_basis_points / 10000) AS expected,
         COALESCE(l.payout_amount, 0) + COALESCE(a.total, 0) + COALESCE(c.total, 0) AS actual,
         l.id AS line_id, a.total AS adjusted, c.total AS carried
  FROM source_transaction t
  JOIN (
    SELECT st.id AS tx_id, st.backfilled_refund_amount + COALESCE(SUM(sr.refund_amount), 0) AS refunded
    FROM source_transaction st
    LEFT JOIN refund_reflection rr ON rr.source_transaction_id = st.id
    LEFT JOIN source_refund sr ON sr.id = rr.source_refund_id
    GROUP BY st.id, st.backfilled_refund_amount
  ) r ON r.tx_id = t.id
  LEFT JOIN settlement_line_item l ON l.source_transaction_id = t.id
  LEFT JOIN (
    SELECT source_transaction_id, SUM(amount) AS total FROM settlement_adjustment
    WHERE source_type IN ('REFUND', 'TRANSACTION') GROUP BY source_transaction_id
  ) a ON a.source_transaction_id = t.id
  LEFT JOIN (
    SELECT source_transaction_id, SUM(amount) AS total FROM carryover_adjustment
    WHERE status = 'PENDING' GROUP BY source_transaction_id
  ) c ON c.source_transaction_id = t.id
) checked
WHERE (line_id IS NOT NULL OR adjusted IS NOT NULL OR carried IS NOT NULL) AND expected <> actual
"""


def integrity_violations(session: Session) -> list[dict[str, Any]]:
    """점검 6: 표 사이 중복(DB 제약으로 막을 수 없는 것). [{check, count}]."""
    results: list[dict[str, Any]] = []

    pending_with_adjustment = session.scalar(
        select(func.count())
        .select_from(CarryoverAdjustment)
        .join(
            SettlementAdjustment,
            and_(
                SettlementAdjustment.source_type == CarryoverAdjustment.source_type,
                SettlementAdjustment.source_id == CarryoverAdjustment.source_id,
            ),
        )
        .where(CarryoverAdjustment.status == "PENDING")
    )
    applied_mismatch = session.scalar(
        select(func.count())
        .select_from(CarryoverAdjustment)
        .outerjoin(
            SettlementAdjustment,
            SettlementAdjustment.id == CarryoverAdjustment.applied_adjustment_id,
        )
        .where(
            CarryoverAdjustment.status == "APPLIED",
            (SettlementAdjustment.id.is_(None))
            | (SettlementAdjustment.source_type != CarryoverAdjustment.source_type)
            | (SettlementAdjustment.source_id != CarryoverAdjustment.source_id),
        )
    )
    late_with_line = session.scalar(
        select(func.count())
        .select_from(SettlementAdjustment)
        .join(
            SettlementLineItem,
            cast(SettlementLineItem.source_transaction_id, String)
            == SettlementAdjustment.source_id,
        )
        .where(SettlementAdjustment.source_type == "TRANSACTION")
    )
    late_pending_with_line = session.scalar(
        select(func.count())
        .select_from(CarryoverAdjustment)
        .join(
            SettlementLineItem,
            cast(SettlementLineItem.source_transaction_id, String) == CarryoverAdjustment.source_id,
        )
        .where(CarryoverAdjustment.source_type == "TRANSACTION")
    )
    transaction_mismatch = session.scalar(text(TRANSACTION_PAYOUT_MISMATCH))
    for check, count in (
        ("transaction_payout_mismatch", transaction_mismatch),
        ("pending_carryover_with_adjustment", pending_with_adjustment),
        ("applied_carryover_mismatch", applied_mismatch),
        (
            "late_transaction_with_line_item",
            int(late_with_line or 0) + int(late_pending_with_line or 0),
        ),
    ):
        if count:
            results.append({"check": check, "count": int(count)})
    return results
