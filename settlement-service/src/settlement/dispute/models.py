"""U11 이의 표 (entities.md). 마이그레이션은 Alembic 0004입니다."""

from __future__ import annotations

from datetime import datetime

from sqlalchemy import BigInteger, CheckConstraint, ForeignKey, Index, String
from sqlalchemy.orm import Mapped, mapped_column

from settlement.db import Base, UtcDateTime
from settlement.source_ingestion.models import in_check

SUBMITTED = "SUBMITTED"
APPROVED = "APPROVED"
REJECTED = "REJECTED"
STATUSES = (SUBMITTED, APPROVED, REJECTED)
ACTOR_TYPES = ("HOST", "ADMIN")

CONTENT_MAX = 2000
REASON_MAX = 500

# 상태별 결정 필드 조합 (entities.md entity_constraints)
DECISION_FIELDS_CHECK = (
    "(status = 'SUBMITTED' AND decision_reason IS NULL AND adjustment_amount IS NULL "
    "AND adjustment_id IS NULL AND decided_at IS NULL AND decided_by IS NULL) OR "
    "(status = 'APPROVED' AND decision_reason IS NOT NULL AND adjustment_amount IS NOT NULL "
    "AND adjustment_amount <> 0 AND adjustment_id IS NOT NULL AND decided_at IS NOT NULL "
    "AND decided_by IS NOT NULL) OR "
    "(status = 'REJECTED' AND decision_reason IS NOT NULL AND adjustment_amount IS NULL "
    "AND adjustment_id IS NULL AND decided_at IS NOT NULL AND decided_by IS NOT NULL)"
)


class SettlementDispute(Base):
    __tablename__ = "settlement_dispute"
    __table_args__ = (
        CheckConstraint(in_check("status", STATUSES), name="ck_dispute_status"),
        CheckConstraint(DECISION_FIELDS_CHECK, name="ck_dispute_decision_fields"),
        Index("ix_dispute_statement_status", "statement_id", "status"),
        Index("ix_dispute_status_submitted", "status", "submitted_at"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    statement_id: Mapped[int] = mapped_column(
        BigInteger,
        ForeignKey("settlement_statement.id", name="fk_dispute_statement"),
        nullable=False,
    )
    host_id: Mapped[int] = mapped_column(BigInteger, nullable=False)
    content: Mapped[str] = mapped_column(String(CONTENT_MAX), nullable=False)
    status: Mapped[str] = mapped_column(String(10), nullable=False)
    decision_reason: Mapped[str | None] = mapped_column(String(REASON_MAX), nullable=True)
    adjustment_amount: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    adjustment_id: Mapped[int | None] = mapped_column(
        BigInteger,
        ForeignKey("settlement_adjustment.id", name="fk_dispute_adjustment"),
        nullable=True,
    )
    submitted_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)
    decided_at: Mapped[datetime | None] = mapped_column(UtcDateTime(fsp=6), nullable=True)
    decided_by: Mapped[str | None] = mapped_column(String(64), nullable=True)


class DisputeStatusHistory(Base):
    __tablename__ = "dispute_status_history"
    __table_args__ = (
        CheckConstraint(
            "from_status IS NULL OR from_status = 'SUBMITTED'",
            name="ck_dispute_history_from_status",
        ),
        CheckConstraint(in_check("to_status", STATUSES), name="ck_dispute_history_to_status"),
        CheckConstraint(in_check("actor_type", ACTOR_TYPES), name="ck_dispute_history_actor_type"),
        Index("ix_dispute_history_dispute", "dispute_id", "changed_at"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    dispute_id: Mapped[int] = mapped_column(
        BigInteger,
        ForeignKey("settlement_dispute.id", name="fk_dispute_history_dispute"),
        nullable=False,
    )
    from_status: Mapped[str | None] = mapped_column(String(10), nullable=True)
    to_status: Mapped[str] = mapped_column(String(10), nullable=False)
    actor_type: Mapped[str] = mapped_column(String(10), nullable=False)
    actor_id: Mapped[str] = mapped_column(String(64), nullable=False)
    reason: Mapped[str | None] = mapped_column(String(REASON_MAX), nullable=True)
    changed_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)
