"""source ingestion tables

Revision ID: 0002
Revises: 0001
Create Date: 2026-11-29

원천 사건 수집(U9) 표 10개와 잠금 행 source_ingestion, ingestion_state 첫 행(entities.md 물리 타입).
upgrade에는 표·컬럼 삭제, DELETE, TRUNCATE가 없습니다(NFR5).
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op
from sqlalchemy.dialects import mysql

revision: str = "0002"
down_revision: str | None = "0001"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def _in(column: str, values: tuple[str, ...]) -> str:
    return f"{column} IN ({', '.join(repr(value) for value in values)})"


def _ts(name: str, nullable: bool = False) -> sa.Column:
    return sa.Column(name, mysql.DATETIME(fsp=6), nullable=nullable)


def upgrade() -> None:
    ingestion_state = op.create_table(
        "ingestion_state",
        sa.Column("id", sa.SmallInteger(), primary_key=True, autoincrement=False),
        sa.Column("committed_position", sa.BigInteger(), nullable=False),
        sa.Column("scanned_position", sa.BigInteger(), nullable=False),
        _ts("last_run_at", nullable=True),
        sa.CheckConstraint("id = 1", name="ck_ingestion_state_single_row"),
        sa.CheckConstraint(
            "committed_position >= 0 AND committed_position <= scanned_position",
            name="ck_ingestion_state_positions",
        ),
        mysql_engine="InnoDB",
    )
    op.create_table(
        "outbox_gap",
        sa.Column("sequence", sa.BigInteger(), primary_key=True, autoincrement=False),
        sa.Column("status", sa.String(10), nullable=False),
        _ts("first_seen_at"),
        _ts("expired_at", nullable=True),
        _ts("resolved_at", nullable=True),
        sa.Column("resolution", sa.String(20), nullable=True),
        sa.Column("resolved_by", sa.String(64), nullable=True),
        sa.Column("reason", sa.String(500), nullable=True),
        sa.CheckConstraint(
            _in("status", ("PENDING", "EXPIRED", "RESOLVED")), name="ck_outbox_gap_status"
        ),
        sa.CheckConstraint(
            "resolution IS NULL OR " + _in("resolution", ("EVENT_ARRIVED", "ROLLBACK_CONFIRMED")),
            name="ck_outbox_gap_resolution",
        ),
        mysql_engine="InnoDB",
    )
    op.create_index("ix_outbox_gap_status", "outbox_gap", ["status"])
    op.create_table(
        "processed_event",
        sa.Column("event_id", sa.String(36), primary_key=True),
        sa.Column("sequence", sa.BigInteger(), nullable=False, unique=True),
        sa.Column("event_type", sa.String(50), nullable=False),
        sa.Column("aggregate_type", sa.String(30), nullable=False),
        sa.Column("aggregate_id", sa.BigInteger(), nullable=False),
        _ts("occurred_at"),
        sa.Column("outcome", sa.String(12), nullable=False),
        _ts("processed_at"),
        sa.CheckConstraint(
            _in("outcome", ("APPLIED", "DUPLICATE", "IGNORED", "QUARANTINED", "HELD", "EXCLUDED")),
            name="ck_processed_event_outcome",
        ),
        mysql_engine="InnoDB",
    )
    op.create_index(
        "ix_processed_event_type_occurred", "processed_event", ["event_type", "occurred_at"]
    )
    op.create_table(
        "source_transaction",
        sa.Column("id", sa.BigInteger(), primary_key=True, autoincrement=True),
        sa.Column("payment_id", sa.BigInteger(), nullable=False, unique=True),
        sa.Column("reservation_id", sa.BigInteger(), nullable=False, unique=True),
        sa.Column("accommodation_id", sa.BigInteger(), nullable=False),
        sa.Column("host_id", sa.BigInteger(), nullable=False),
        sa.Column("check_out_date", sa.Date(), nullable=False),
        sa.Column("amount", sa.Integer(), nullable=False),
        _ts("paid_at"),
        sa.Column(
            "commission_rate_version_id",
            sa.BigInteger(),
            sa.ForeignKey("commission_rate_version.id", name="fk_source_transaction_rate_version"),
            nullable=False,
        ),
        sa.Column("commission_rate_basis_points", sa.Integer(), nullable=False),
        sa.Column("backfilled_refund_amount", sa.Integer(), nullable=False),
        sa.Column("origin", sa.String(10), nullable=False),
        sa.Column("source_event_id", sa.String(36), nullable=False),
        sa.Column("created_by", sa.String(64), nullable=True),
        sa.Column("rate_assigned_by", sa.String(64), nullable=True),
        sa.Column("rate_assignment_reason", sa.String(500), nullable=True),
        _ts("created_at"),
        sa.CheckConstraint("amount >= 0", name="ck_source_transaction_amount"),
        sa.CheckConstraint(
            "backfilled_refund_amount >= 0 AND backfilled_refund_amount <= amount",
            name="ck_source_transaction_backfilled_refund",
        ),
        sa.CheckConstraint(
            "commission_rate_basis_points >= 0 AND commission_rate_basis_points <= 9999",
            name="ck_source_transaction_rate",
        ),
        sa.CheckConstraint(
            _in("origin", ("EVENT", "BACKFILL", "ADMIN")), name="ck_source_transaction_origin"
        ),
        mysql_engine="InnoDB",
    )
    op.create_index(
        "ix_source_transaction_statement",
        "source_transaction",
        ["accommodation_id", "host_id", "check_out_date"],
    )
    op.create_table(
        "source_refund",
        sa.Column("id", sa.BigInteger(), primary_key=True, autoincrement=True),
        sa.Column("refund_id", sa.BigInteger(), nullable=False, unique=True),
        sa.Column(
            "source_transaction_id",
            sa.BigInteger(),
            sa.ForeignKey("source_transaction.id", name="fk_source_refund_transaction"),
            nullable=False,
        ),
        sa.Column("payment_id", sa.BigInteger(), nullable=False),
        sa.Column("reservation_id", sa.BigInteger(), nullable=False),
        sa.Column("refund_amount", sa.Integer(), nullable=False),
        _ts("canceled_at"),
        sa.Column("cancel_type", sa.String(30), nullable=False),
        sa.Column("source_event_id", sa.String(36), nullable=False, unique=True),
        _ts("created_at"),
        sa.CheckConstraint("refund_amount >= 1", name="ck_source_refund_amount"),
        mysql_engine="InnoDB",
    )
    op.create_index(
        "ix_source_refund_source_transaction_id", "source_refund", ["source_transaction_id"]
    )
    op.create_table(
        "unpaid_expiry",
        sa.Column("reservation_id", sa.BigInteger(), primary_key=True, autoincrement=False),
        sa.Column("event_id", sa.String(36), nullable=False, unique=True),
        _ts("occurred_at"),
        _ts("created_at"),
        mysql_engine="InnoDB",
    )
    op.create_table(
        "reservation_status_history",
        sa.Column("event_id", sa.String(36), primary_key=True),
        sa.Column("reservation_id", sa.BigInteger(), nullable=False),
        sa.Column("previous_status", sa.String(20), nullable=True),
        sa.Column("new_status", sa.String(20), nullable=False),
        sa.Column("cause", sa.String(30), nullable=False),
        _ts("occurred_at"),
        mysql_engine="InnoDB",
    )
    op.create_index(
        "ix_reservation_status_history_reservation_id",
        "reservation_status_history",
        ["reservation_id"],
    )
    op.create_table(
        "quarantined_event",
        sa.Column("id", sa.BigInteger(), primary_key=True, autoincrement=True),
        sa.Column("event_id", sa.String(36), nullable=False),
        sa.Column("sequence", sa.BigInteger(), nullable=False),
        sa.Column("event_type", sa.String(50), nullable=False),
        sa.Column("reservation_id", sa.BigInteger(), nullable=True),
        sa.Column("kind", sa.String(10), nullable=False),
        sa.Column("reason_code", sa.String(50), nullable=False),
        sa.Column("detail", sa.String(500), nullable=True),
        sa.Column("payload", mysql.JSON(), nullable=False),
        sa.Column("status", sa.String(10), nullable=False),
        _ts("created_at"),
        _ts("resolved_at", nullable=True),
        sa.Column("resolved_by", sa.String(64), nullable=True),
        sa.Column("resolution_reason", sa.String(500), nullable=True),
        sa.Column(
            "open_event_id",
            mysql.CHAR(36),
            sa.Computed("CASE WHEN status = 'OPEN' THEN event_id END", persisted=True),
            unique=True,
        ),
        sa.CheckConstraint(
            _in("kind", ("MALFORMED", "CONFLICT", "HELD")), name="ck_quarantined_event_kind"
        ),
        sa.CheckConstraint(
            _in("status", ("OPEN", "RESOLVED", "EXCLUDED")), name="ck_quarantined_event_status"
        ),
        mysql_engine="InnoDB",
    )
    op.create_index(
        "ix_quarantined_event_reservation_status", "quarantined_event", ["reservation_id", "status"]
    )
    op.create_index("ix_quarantined_event_status_kind", "quarantined_event", ["status", "kind"])
    op.create_table(
        "attribution_review",
        sa.Column("id", sa.BigInteger(), primary_key=True, autoincrement=True),
        sa.Column("reservation_id", sa.BigInteger(), nullable=False, unique=True),
        sa.Column("event_id", sa.String(36), nullable=False, unique=True),
        sa.Column("check_out_date", sa.Date(), nullable=False),
        sa.Column("issues", sa.String(200), nullable=False),
        sa.Column("proposed", mysql.JSON(), nullable=False),
        sa.Column("status", sa.String(10), nullable=False),
        sa.Column(
            "source_transaction_id",
            sa.BigInteger(),
            sa.ForeignKey("source_transaction.id", name="fk_attribution_review_transaction"),
            nullable=True,
        ),
        sa.Column("resolved_by", sa.String(64), nullable=True),
        _ts("resolved_at", nullable=True),
        sa.Column("resolution_reason", sa.String(500), nullable=True),
        _ts("created_at"),
        sa.CheckConstraint(
            _in("status", ("OPEN", "ATTRIBUTED", "EXCLUDED")), name="ck_attribution_review_status"
        ),
        mysql_engine="InnoDB",
    )
    op.create_index("ix_attribution_review_status", "attribution_review", ["status"])
    op.create_table(
        "backfill_marker",
        sa.Column("reservation_id", sa.BigInteger(), primary_key=True, autoincrement=False),
        sa.Column("event_id", sa.String(36), nullable=False, unique=True),
        sa.Column("attribution_status", sa.String(15), nullable=False),
        sa.Column("has_payment", sa.Boolean(), nullable=False),
        sa.Column("fingerprint", mysql.CHAR(64), nullable=False),
        _ts("created_at"),
        sa.CheckConstraint(
            _in("attribution_status", ("CONFIRMED", "NEEDS_REVIEW")),
            name="ck_backfill_marker_attribution_status",
        ),
        mysql_engine="InnoDB",
    )
    op.bulk_insert(ingestion_state, [{"id": 1, "committed_position": 0, "scanned_position": 0}])
    op.bulk_insert(
        sa.table("settlement_lock", sa.column("name", sa.String(64))),
        [{"name": "source_ingestion"}],
    )


def downgrade() -> None:
    """개발 중 되돌리기용입니다. 운영 절차로 쓰지 않습니다(U8 reliability-design 6절과 같음)."""
    for table in (
        "backfill_marker",
        "attribution_review",
        "quarantined_event",
        "reservation_status_history",
        "unpaid_expiry",
        "source_refund",
        "source_transaction",
        "processed_event",
        "outbox_gap",
        "ingestion_state",
    ):
        op.drop_table(table)
    op.execute("DELETE FROM settlement_lock WHERE name = 'source_ingestion'")
