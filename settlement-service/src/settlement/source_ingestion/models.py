"""U9 정산 스키마 표 (entities.md 물리 타입). 마이그레이션은 Alembic 0002입니다."""

from __future__ import annotations

from datetime import date, datetime
from typing import Any

from sqlalchemy import (
    JSON,
    BigInteger,
    Boolean,
    CheckConstraint,
    Computed,
    Date,
    ForeignKey,
    Index,
    Integer,
    SmallInteger,
    String,
)
from sqlalchemy.dialects import mysql
from sqlalchemy.orm import Mapped, mapped_column

from settlement.db import Base, UtcDateTime

INGESTION_LOCK = "source_ingestion"

# 열거 값(varchar + 검사 제약). 값 목록은 마이그레이션과 같아야 합니다.
GAP_STATUSES = ("PENDING", "EXPIRED", "RESOLVED")
GAP_RESOLUTIONS = ("EVENT_ARRIVED", "ROLLBACK_CONFIRMED")
OUTCOMES = ("APPLIED", "DUPLICATE", "IGNORED", "QUARANTINED", "HELD", "EXCLUDED")
ORIGINS = ("EVENT", "BACKFILL", "ADMIN")
KINDS = ("MALFORMED", "CONFLICT", "HELD")
QUARANTINE_STATUSES = ("OPEN", "RESOLVED", "EXCLUDED")
REVIEW_STATUSES = ("OPEN", "ATTRIBUTED", "EXCLUDED")
ATTRIBUTION_STATUSES = ("CONFIRMED", "NEEDS_REVIEW")


def in_check(column: str, values: tuple[str, ...]) -> str:
    return f"{column} IN ({', '.join(repr(value) for value in values)})"


class IngestionState(Base):
    __tablename__ = "ingestion_state"
    __table_args__ = (
        CheckConstraint("id = 1", name="ck_ingestion_state_single_row"),
        CheckConstraint(
            "committed_position >= 0 AND committed_position <= scanned_position",
            name="ck_ingestion_state_positions",
        ),
    )

    id: Mapped[int] = mapped_column(SmallInteger, primary_key=True, autoincrement=False)
    committed_position: Mapped[int] = mapped_column(BigInteger, nullable=False, default=0)
    scanned_position: Mapped[int] = mapped_column(BigInteger, nullable=False, default=0)
    last_run_at: Mapped[datetime | None] = mapped_column(UtcDateTime(fsp=6), nullable=True)


class OutboxGap(Base):
    __tablename__ = "outbox_gap"
    __table_args__ = (
        CheckConstraint(in_check("status", GAP_STATUSES), name="ck_outbox_gap_status"),
        CheckConstraint(
            "resolution IS NULL OR " + in_check("resolution", GAP_RESOLUTIONS),
            name="ck_outbox_gap_resolution",
        ),
        Index("ix_outbox_gap_status", "status"),
    )

    sequence: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=False)
    status: Mapped[str] = mapped_column(String(10), nullable=False)
    first_seen_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)
    expired_at: Mapped[datetime | None] = mapped_column(UtcDateTime(fsp=6), nullable=True)
    resolved_at: Mapped[datetime | None] = mapped_column(UtcDateTime(fsp=6), nullable=True)
    resolution: Mapped[str | None] = mapped_column(String(20), nullable=True)
    resolved_by: Mapped[str | None] = mapped_column(String(64), nullable=True)
    reason: Mapped[str | None] = mapped_column(String(500), nullable=True)


class ProcessedEvent(Base):
    __tablename__ = "processed_event"
    __table_args__ = (
        CheckConstraint(in_check("outcome", OUTCOMES), name="ck_processed_event_outcome"),
        Index("ix_processed_event_type_occurred", "event_type", "occurred_at"),
    )

    event_id: Mapped[str] = mapped_column(String(36), primary_key=True)
    sequence: Mapped[int] = mapped_column(BigInteger, nullable=False, unique=True)
    event_type: Mapped[str] = mapped_column(String(50), nullable=False)
    aggregate_type: Mapped[str] = mapped_column(String(30), nullable=False)
    aggregate_id: Mapped[int] = mapped_column(BigInteger, nullable=False)
    occurred_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)
    outcome: Mapped[str] = mapped_column(String(12), nullable=False)
    processed_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)


class SourceTransaction(Base):
    __tablename__ = "source_transaction"
    __table_args__ = (
        CheckConstraint("amount >= 0", name="ck_source_transaction_amount"),
        CheckConstraint(
            "backfilled_refund_amount >= 0 AND backfilled_refund_amount <= amount",
            name="ck_source_transaction_backfilled_refund",
        ),
        CheckConstraint(
            "commission_rate_basis_points >= 0 AND commission_rate_basis_points <= 9999",
            name="ck_source_transaction_rate",
        ),
        CheckConstraint(in_check("origin", ORIGINS), name="ck_source_transaction_origin"),
        Index("ix_source_transaction_statement", "accommodation_id", "host_id", "check_out_date"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    payment_id: Mapped[int] = mapped_column(BigInteger, nullable=False, unique=True)
    reservation_id: Mapped[int] = mapped_column(BigInteger, nullable=False, unique=True)
    accommodation_id: Mapped[int] = mapped_column(BigInteger, nullable=False)
    host_id: Mapped[int] = mapped_column(BigInteger, nullable=False)
    check_out_date: Mapped[date] = mapped_column(Date, nullable=False)
    amount: Mapped[int] = mapped_column(Integer, nullable=False)
    paid_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)
    commission_rate_version_id: Mapped[int] = mapped_column(
        BigInteger,
        ForeignKey("commission_rate_version.id", name="fk_source_transaction_rate_version"),
        nullable=False,
    )
    commission_rate_basis_points: Mapped[int] = mapped_column(Integer, nullable=False)
    backfilled_refund_amount: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    origin: Mapped[str] = mapped_column(String(10), nullable=False)
    source_event_id: Mapped[str] = mapped_column(String(36), nullable=False)
    created_by: Mapped[str | None] = mapped_column(String(64), nullable=True)
    rate_assigned_by: Mapped[str | None] = mapped_column(String(64), nullable=True)
    rate_assignment_reason: Mapped[str | None] = mapped_column(String(500), nullable=True)
    created_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)


class SourceRefund(Base):
    __tablename__ = "source_refund"
    __table_args__ = (CheckConstraint("refund_amount >= 1", name="ck_source_refund_amount"),)

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    refund_id: Mapped[int] = mapped_column(BigInteger, nullable=False, unique=True)
    source_transaction_id: Mapped[int] = mapped_column(
        BigInteger,
        ForeignKey("source_transaction.id", name="fk_source_refund_transaction"),
        nullable=False,
        index=True,
    )
    payment_id: Mapped[int] = mapped_column(BigInteger, nullable=False)
    reservation_id: Mapped[int] = mapped_column(BigInteger, nullable=False)
    refund_amount: Mapped[int] = mapped_column(Integer, nullable=False)
    canceled_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)
    cancel_type: Mapped[str] = mapped_column(String(30), nullable=False)
    source_event_id: Mapped[str] = mapped_column(String(36), nullable=False, unique=True)
    created_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)


class UnpaidExpiry(Base):
    __tablename__ = "unpaid_expiry"

    reservation_id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=False)
    event_id: Mapped[str] = mapped_column(String(36), nullable=False, unique=True)
    occurred_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)
    created_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)


class ReservationStatusHistory(Base):
    __tablename__ = "reservation_status_history"

    event_id: Mapped[str] = mapped_column(String(36), primary_key=True)
    reservation_id: Mapped[int] = mapped_column(BigInteger, nullable=False, index=True)
    previous_status: Mapped[str | None] = mapped_column(String(20), nullable=True)
    new_status: Mapped[str] = mapped_column(String(20), nullable=False)
    cause: Mapped[str] = mapped_column(String(30), nullable=False)
    occurred_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)


class QuarantinedEvent(Base):
    __tablename__ = "quarantined_event"
    __table_args__ = (
        CheckConstraint(in_check("kind", KINDS), name="ck_quarantined_event_kind"),
        CheckConstraint(
            in_check("status", QUARANTINE_STATUSES), name="ck_quarantined_event_status"
        ),
        Index("ix_quarantined_event_reservation_status", "reservation_id", "status"),
        Index("ix_quarantined_event_status_kind", "status", "kind"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    event_id: Mapped[str] = mapped_column(String(36), nullable=False)
    sequence: Mapped[int] = mapped_column(BigInteger, nullable=False)
    event_type: Mapped[str] = mapped_column(String(50), nullable=False)
    reservation_id: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    kind: Mapped[str] = mapped_column(String(10), nullable=False)
    reason_code: Mapped[str] = mapped_column(String(50), nullable=False)
    detail: Mapped[str | None] = mapped_column(String(500), nullable=True)
    payload: Mapped[Any] = mapped_column(JSON, nullable=False)
    status: Mapped[str] = mapped_column(String(10), nullable=False)
    created_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)
    resolved_at: Mapped[datetime | None] = mapped_column(UtcDateTime(fsp=6), nullable=True)
    resolved_by: Mapped[str | None] = mapped_column(String(64), nullable=True)
    resolution_reason: Mapped[str | None] = mapped_column(String(500), nullable=True)
    # OPEN인 행만 사건당 하나(MySQL에는 부분 유일 인덱스가 없어 생성 열 + 유일 인덱스).
    open_event_id: Mapped[str | None] = mapped_column(
        mysql.CHAR(36),
        Computed("CASE WHEN status = 'OPEN' THEN event_id END", persisted=True),
        unique=True,
    )


class AttributionReview(Base):
    __tablename__ = "attribution_review"
    __table_args__ = (
        CheckConstraint(in_check("status", REVIEW_STATUSES), name="ck_attribution_review_status"),
        Index("ix_attribution_review_status", "status"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    reservation_id: Mapped[int] = mapped_column(BigInteger, nullable=False, unique=True)
    event_id: Mapped[str] = mapped_column(String(36), nullable=False, unique=True)
    check_out_date: Mapped[date] = mapped_column(Date, nullable=False)
    issues: Mapped[str] = mapped_column(String(200), nullable=False)
    proposed: Mapped[Any] = mapped_column(JSON, nullable=False)
    status: Mapped[str] = mapped_column(String(10), nullable=False)
    source_transaction_id: Mapped[int | None] = mapped_column(
        BigInteger,
        ForeignKey("source_transaction.id", name="fk_attribution_review_transaction"),
        nullable=True,
    )
    resolved_by: Mapped[str | None] = mapped_column(String(64), nullable=True)
    resolved_at: Mapped[datetime | None] = mapped_column(UtcDateTime(fsp=6), nullable=True)
    resolution_reason: Mapped[str | None] = mapped_column(String(500), nullable=True)
    created_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)


class BackfillMarker(Base):
    __tablename__ = "backfill_marker"
    __table_args__ = (
        CheckConstraint(
            in_check("attribution_status", ATTRIBUTION_STATUSES),
            name="ck_backfill_marker_attribution_status",
        ),
    )

    reservation_id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=False)
    event_id: Mapped[str] = mapped_column(String(36), nullable=False, unique=True)
    attribution_status: Mapped[str] = mapped_column(String(15), nullable=False)
    has_payment: Mapped[bool] = mapped_column(Boolean, nullable=False)
    fingerprint: Mapped[str] = mapped_column(mysql.CHAR(64), nullable=False)
    created_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)
