"""정산서 쪽(U10)이 쓰는 조회 함수 (계약 C9, rules.md BR10.1).

U9는 정산서를 만들지 않습니다. 원천 거래·원천 환불·대사 결과만 돌려줍니다.
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import date, datetime
from typing import Any

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from settlement.source_ingestion.models import SourceRefund, SourceTransaction
from settlement.source_ingestion.reconciliation import reconcile
from settlement.source_ingestion.settings import IngestionSettings


@dataclass(frozen=True)
class SourceTransactionView:
    id: int
    payment_id: int
    reservation_id: int
    accommodation_id: int
    host_id: int
    check_out_date: date
    amount: int
    paid_at: datetime
    commission_rate_version_id: int
    commission_rate_basis_points: int
    refunded_amount: int
    origin: str


@dataclass(frozen=True)
class SourceRefundView:
    id: int
    refund_id: int
    source_transaction_id: int
    payment_id: int
    reservation_id: int
    refund_amount: int
    canceled_at: datetime


def _next_month(first_day: date) -> date:
    return date(first_day.year + (first_day.month == 12), first_day.month % 12 + 1, 1)


def find_source_transactions(
    session: Session, accommodation_id: int, host_id: int, checkout_month: date
) -> list[SourceTransactionView]:
    """체크아웃 날짜(KST)가 그 달인 원천 거래와 누적 환불(초기 반영 합산 + 원천 환불)."""
    first = checkout_month.replace(day=1)
    refunds = (
        select(
            SourceRefund.source_transaction_id, func.sum(SourceRefund.refund_amount).label("total")
        )
        .group_by(SourceRefund.source_transaction_id)
        .subquery()
    )
    rows = session.execute(
        select(SourceTransaction, func.coalesce(refunds.c.total, 0))
        .outerjoin(refunds, refunds.c.source_transaction_id == SourceTransaction.id)
        .where(
            SourceTransaction.accommodation_id == accommodation_id,
            SourceTransaction.host_id == host_id,
            SourceTransaction.check_out_date >= first,
            SourceTransaction.check_out_date < _next_month(first),
        )
        .order_by(SourceTransaction.check_out_date, SourceTransaction.id)
    ).all()
    return [
        SourceTransactionView(
            id=tx.id,
            payment_id=tx.payment_id,
            reservation_id=tx.reservation_id,
            accommodation_id=tx.accommodation_id,
            host_id=tx.host_id,
            check_out_date=tx.check_out_date,
            amount=tx.amount,
            paid_at=tx.paid_at,
            commission_rate_version_id=tx.commission_rate_version_id,
            commission_rate_basis_points=tx.commission_rate_basis_points,
            refunded_amount=int(tx.backfilled_refund_amount) + int(total),
            origin=tx.origin,
        )
        for tx, total in rows
    ]


def find_refunds_since(session: Session, position: int) -> list[SourceRefundView]:
    """원천 환불 ID가 position보다 큰 환불을 ID 순으로(확정 후 환불 조정용)."""
    rows = session.scalars(
        select(SourceRefund).where(SourceRefund.id > position).order_by(SourceRefund.id)
    )
    return [
        SourceRefundView(
            id=r.id,
            refund_id=r.refund_id,
            source_transaction_id=r.source_transaction_id,
            payment_id=r.payment_id,
            reservation_id=r.reservation_id,
            refund_amount=r.refund_amount,
            canceled_at=r.canceled_at,
        )
        for r in rows
    ]


def reconciliation_status(session: Session, settings: IngestionSettings) -> dict[str, Any]:
    return reconcile(session, settings)
