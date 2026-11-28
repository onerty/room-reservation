"""U10 정산서 표 (entities.md 물리 타입). 마이그레이션은 Alembic 0003입니다."""

from __future__ import annotations

from datetime import date, datetime
from typing import Any

from sqlalchemy import (
    JSON,
    BigInteger,
    CheckConstraint,
    Date,
    ForeignKey,
    Index,
    Integer,
    String,
    UniqueConstraint,
)
from sqlalchemy.orm import Mapped, mapped_column

from settlement.db import Base, UtcDateTime
from settlement.source_ingestion.models import in_check

STATEMENT_JOBS_LOCK = "statement_jobs"

DRAFT = "DRAFT"
PAYOUT_PENDING = "PAYOUT_PENDING"
RECOVERY_PENDING = "RECOVERY_PENDING"
NO_ACTION_REQUIRED = "NO_ACTION_REQUIRED"
PAID = "PAID"
RECOVERED = "RECOVERED"
STATUSES = (DRAFT, PAYOUT_PENDING, RECOVERY_PENDING, NO_ACTION_REQUIRED, PAID, RECOVERED)
UNPROCESSED = (PAYOUT_PENDING, RECOVERY_PENDING, NO_ACTION_REQUIRED)
PROCESSED = (PAID, RECOVERED)
OPEN_FOR_ADJUSTMENT = (DRAFT, *UNPROCESSED)

ADJUSTMENT_TYPES = ("REFUND", "LATE_TRANSACTION", "DISPUTE", "CARRYOVER")
SOURCE_TYPES = ("REFUND", "TRANSACTION", "DISPUTE")
CARRYOVER_SOURCE_TYPES = ("REFUND", "TRANSACTION")
CARRYOVER_STATUSES = ("PENDING", "APPLIED")
ACTOR_TYPES = ("ADMIN", "SYSTEM")
CAUSES = ("CREATED", "CONFIRMED", "ADJUSTED", "PAID", "RECOVERED")
RECORD_TYPES = ("PAID", "RECOVERED")
RUN_STATUSES = ("RUNNING", "COMPLETED")


class SettlementStatement(Base):
    __tablename__ = "settlement_statement"
    __table_args__ = (
        UniqueConstraint(
            "accommodation_id", "host_id", "target_month", name="uq_settlement_statement_key"
        ),
        CheckConstraint(in_check("status", STATUSES), name="ck_settlement_statement_status"),
        CheckConstraint(
            "total_amount = line_total + adjustment_total", name="ck_settlement_statement_total"
        ),
        CheckConstraint("DAYOFMONTH(target_month) = 1", name="ck_settlement_statement_month"),
        CheckConstraint("version >= 1", name="ck_settlement_statement_version"),
        CheckConstraint(
            "status = 'DRAFT' OR (confirmed_at IS NOT NULL AND confirmed_by IS NOT NULL)",
            name="ck_settlement_statement_confirmed",
        ),
        Index("ix_settlement_statement_month_status", "target_month", "status"),
        Index("ix_settlement_statement_host_month", "host_id", "target_month"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    accommodation_id: Mapped[int] = mapped_column(BigInteger, nullable=False)
    host_id: Mapped[int] = mapped_column(BigInteger, nullable=False)
    target_month: Mapped[date] = mapped_column(Date, nullable=False)
    status: Mapped[str] = mapped_column(String(20), nullable=False)
    line_total: Mapped[int] = mapped_column(BigInteger, nullable=False, default=0)
    adjustment_total: Mapped[int] = mapped_column(BigInteger, nullable=False, default=0)
    total_amount: Mapped[int] = mapped_column(BigInteger, nullable=False, default=0)
    payout_due_date: Mapped[date] = mapped_column(Date, nullable=False)
    confirmed_at: Mapped[datetime | None] = mapped_column(UtcDateTime(fsp=6), nullable=True)
    confirmed_by: Mapped[str | None] = mapped_column(String(64), nullable=True)
    confirm_override_reason: Mapped[str | None] = mapped_column(String(500), nullable=True)
    version: Mapped[int] = mapped_column(Integer, nullable=False, default=1)
    created_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)
    updated_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)


class SettlementLineItem(Base):
    __tablename__ = "settlement_line_item"
    __table_args__ = (
        CheckConstraint("paid_amount >= 0", name="ck_line_item_paid"),
        CheckConstraint(
            "refund_amount_total >= 0 AND refund_amount_total <= paid_amount",
            name="ck_line_item_refund",
        ),
        CheckConstraint(
            "backfilled_refund_amount >= 0 AND backfilled_refund_amount <= refund_amount_total",
            name="ck_line_item_backfilled",
        ),
        CheckConstraint(
            "applied_rate_basis_points >= 0 AND applied_rate_basis_points <= 9999",
            name="ck_line_item_rate",
        ),
        CheckConstraint("commission >= 0 AND payout_amount >= 0", name="ck_line_item_amounts"),
        CheckConstraint(
            "payout_amount = paid_amount - refund_amount_total - commission",
            name="ck_line_item_payout",
        ),
        Index("ix_line_item_statement", "statement_id"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    statement_id: Mapped[int] = mapped_column(
        BigInteger,
        ForeignKey("settlement_statement.id", name="fk_line_item_statement"),
        nullable=False,
    )
    source_transaction_id: Mapped[int] = mapped_column(
        BigInteger,
        ForeignKey("source_transaction.id", name="fk_line_item_source_transaction"),
        nullable=False,
        unique=True,
    )
    reservation_id: Mapped[int] = mapped_column(BigInteger, nullable=False)
    payment_id: Mapped[int] = mapped_column(BigInteger, nullable=False)
    check_out_date: Mapped[date] = mapped_column(Date, nullable=False)
    paid_amount: Mapped[int] = mapped_column(Integer, nullable=False)
    refund_amount_total: Mapped[int] = mapped_column(Integer, nullable=False)
    backfilled_refund_amount: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    applied_rate_basis_points: Mapped[int] = mapped_column(Integer, nullable=False)
    applied_rate_version_id: Mapped[int] = mapped_column(
        BigInteger,
        ForeignKey("commission_rate_version.id", name="fk_line_item_rate_version"),
        nullable=False,
    )
    commission: Mapped[int] = mapped_column(Integer, nullable=False)
    payout_amount: Mapped[int] = mapped_column(Integer, nullable=False)
    created_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)
    updated_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)


class SettlementAdjustment(Base):
    __tablename__ = "settlement_adjustment"
    __table_args__ = (
        UniqueConstraint("source_type", "source_id", name="uq_adjustment_source"),
        CheckConstraint(in_check("adjustment_type", ADJUSTMENT_TYPES), name="ck_adjustment_type"),
        CheckConstraint(in_check("source_type", SOURCE_TYPES), name="ck_adjustment_source_type"),
        CheckConstraint(
            "source_type = 'DISPUTE' OR (source_transaction_id IS NOT NULL "
            "AND previous_payout_amount IS NOT NULL AND recalculated_payout_amount IS NOT NULL "
            "AND amount = recalculated_payout_amount - previous_payout_amount)",
            name="ck_adjustment_payout_delta",
        ),
        Index("ix_adjustment_statement", "statement_id"),
        Index("ix_adjustment_source_transaction", "source_transaction_id"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    statement_id: Mapped[int] = mapped_column(
        BigInteger,
        ForeignKey("settlement_statement.id", name="fk_adjustment_statement"),
        nullable=False,
    )
    adjustment_type: Mapped[str] = mapped_column(String(20), nullable=False)
    source_type: Mapped[str] = mapped_column(String(12), nullable=False)
    source_id: Mapped[str] = mapped_column(String(64), nullable=False)
    source_transaction_id: Mapped[int | None] = mapped_column(
        BigInteger,
        ForeignKey("source_transaction.id", name="fk_adjustment_source_transaction"),
        nullable=True,
    )
    amount: Mapped[int] = mapped_column(BigInteger, nullable=False)
    previous_payout_amount: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    recalculated_payout_amount: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    origin_statement_id: Mapped[int | None] = mapped_column(
        BigInteger,
        ForeignKey("settlement_statement.id", name="fk_adjustment_origin_statement"),
        nullable=True,
    )
    reason: Mapped[str] = mapped_column(String(500), nullable=False)
    created_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)
    created_by: Mapped[str] = mapped_column(String(64), nullable=False)


class CarryoverAdjustment(Base):
    __tablename__ = "carryover_adjustment"
    __table_args__ = (
        UniqueConstraint("source_type", "source_id", name="uq_carryover_source"),
        CheckConstraint(
            in_check("source_type", CARRYOVER_SOURCE_TYPES), name="ck_carryover_source_type"
        ),
        CheckConstraint(in_check("status", CARRYOVER_STATUSES), name="ck_carryover_status"),
        CheckConstraint(
            "amount = recalculated_payout_amount - previous_payout_amount",
            name="ck_carryover_payout_delta",
        ),
        CheckConstraint(
            "status = 'PENDING' OR (applied_statement_id IS NOT NULL "
            "AND applied_adjustment_id IS NOT NULL AND applied_at IS NOT NULL)",
            name="ck_carryover_applied",
        ),
        Index("ix_carryover_key_status", "accommodation_id", "host_id", "status"),
        Index("ix_carryover_source_transaction", "source_transaction_id"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    accommodation_id: Mapped[int] = mapped_column(BigInteger, nullable=False)
    host_id: Mapped[int] = mapped_column(BigInteger, nullable=False)
    source_type: Mapped[str] = mapped_column(String(12), nullable=False)
    source_id: Mapped[str] = mapped_column(String(64), nullable=False)
    source_transaction_id: Mapped[int] = mapped_column(
        BigInteger,
        ForeignKey("source_transaction.id", name="fk_carryover_source_transaction"),
        nullable=False,
    )
    amount: Mapped[int] = mapped_column(BigInteger, nullable=False)
    previous_payout_amount: Mapped[int] = mapped_column(BigInteger, nullable=False)
    recalculated_payout_amount: Mapped[int] = mapped_column(BigInteger, nullable=False)
    origin_statement_id: Mapped[int] = mapped_column(
        BigInteger,
        ForeignKey("settlement_statement.id", name="fk_carryover_origin_statement"),
        nullable=False,
    )
    reason: Mapped[str] = mapped_column(String(500), nullable=False)
    status: Mapped[str] = mapped_column(String(10), nullable=False)
    applied_statement_id: Mapped[int | None] = mapped_column(
        BigInteger,
        ForeignKey("settlement_statement.id", name="fk_carryover_applied_statement"),
        nullable=True,
    )
    applied_adjustment_id: Mapped[int | None] = mapped_column(
        BigInteger,
        ForeignKey("settlement_adjustment.id", name="fk_carryover_applied_adjustment"),
        nullable=True,
    )
    created_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)
    applied_at: Mapped[datetime | None] = mapped_column(UtcDateTime(fsp=6), nullable=True)


class RefundReflection(Base):
    __tablename__ = "refund_reflection"
    __table_args__ = (
        CheckConstraint(
            "(line_item_id IS NULL) <> (adjustment_key IS NULL)", name="ck_reflection_target"
        ),
        Index("ix_reflection_source_transaction", "source_transaction_id"),
        Index("ix_reflection_line_item", "line_item_id"),
    )

    source_refund_id: Mapped[int] = mapped_column(
        BigInteger,
        ForeignKey("source_refund.id", name="fk_reflection_source_refund"),
        primary_key=True,
        autoincrement=False,
    )
    refund_id: Mapped[int] = mapped_column(BigInteger, nullable=False)
    source_transaction_id: Mapped[int] = mapped_column(BigInteger, nullable=False)
    line_item_id: Mapped[int | None] = mapped_column(
        BigInteger,
        ForeignKey("settlement_line_item.id", name="fk_reflection_line_item"),
        nullable=True,
    )
    adjustment_key: Mapped[str | None] = mapped_column(String(80), nullable=True)
    reflected_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)


class StatementStatusHistory(Base):
    __tablename__ = "statement_status_history"
    __table_args__ = (
        CheckConstraint(
            "from_status IS NULL OR " + in_check("from_status", STATUSES),
            name="ck_history_from_status",
        ),
        CheckConstraint(in_check("to_status", STATUSES), name="ck_history_to_status"),
        CheckConstraint(in_check("actor_type", ACTOR_TYPES), name="ck_history_actor_type"),
        CheckConstraint(in_check("cause", CAUSES), name="ck_history_cause"),
        Index("ix_history_statement", "statement_id", "changed_at"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    statement_id: Mapped[int] = mapped_column(
        BigInteger,
        ForeignKey("settlement_statement.id", name="fk_history_statement"),
        nullable=False,
    )
    from_status: Mapped[str | None] = mapped_column(String(20), nullable=True)
    to_status: Mapped[str] = mapped_column(String(20), nullable=False)
    total_amount_at_change: Mapped[int] = mapped_column(BigInteger, nullable=False)
    actor_type: Mapped[str] = mapped_column(String(10), nullable=False)
    actor_id: Mapped[str] = mapped_column(String(64), nullable=False)
    cause: Mapped[str] = mapped_column(String(12), nullable=False)
    reason: Mapped[str | None] = mapped_column(String(500), nullable=True)
    warnings: Mapped[Any | None] = mapped_column(JSON, nullable=True)
    changed_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)


class PayoutRecord(Base):
    __tablename__ = "payout_record"
    __table_args__ = (
        CheckConstraint(in_check("record_type", RECORD_TYPES), name="ck_payout_record_type"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    statement_id: Mapped[int] = mapped_column(
        BigInteger,
        ForeignKey("settlement_statement.id", name="fk_payout_record_statement"),
        nullable=False,
        unique=True,
    )
    record_type: Mapped[str] = mapped_column(String(10), nullable=False)
    processed_amount: Mapped[int] = mapped_column(BigInteger, nullable=False)
    recorded_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)
    recorded_by: Mapped[str] = mapped_column(String(64), nullable=False)
    memo: Mapped[str | None] = mapped_column(String(500), nullable=True)


class StatementGenerationRun(Base):
    __tablename__ = "statement_generation_run"
    __table_args__ = (
        CheckConstraint(in_check("status", RUN_STATUSES), name="ck_generation_run_status"),
    )

    target_month: Mapped[date] = mapped_column(Date, primary_key=True)
    status: Mapped[str] = mapped_column(String(10), nullable=False)
    started_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)
    completed_at: Mapped[datetime | None] = mapped_column(UtcDateTime(fsp=6), nullable=True)
    statements_created: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    statements_refreshed: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    attempts: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    triggered_by: Mapped[str] = mapped_column(String(64), nullable=False)
