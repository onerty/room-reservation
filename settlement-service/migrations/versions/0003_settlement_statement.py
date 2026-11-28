"""settlement statement tables

Revision ID: 0003
Revises: 0002
Create Date: 2026-11-29

정산서(U10) 표 8개와 잠금 행 statement_jobs(entities.md 물리 타입).
upgrade에는 표·컬럼 삭제, DELETE, TRUNCATE가 없습니다(NFR5.4).
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op
from sqlalchemy.dialects import mysql

revision: str = "0003"
down_revision: str | None = "0002"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None

STATUSES = (
    "DRAFT",
    "PAYOUT_PENDING",
    "RECOVERY_PENDING",
    "NO_ACTION_REQUIRED",
    "PAID",
    "RECOVERED",
)


def _in(column: str, values: tuple[str, ...]) -> str:
    return f"{column} IN ({', '.join(repr(value) for value in values)})"


def _ts(name: str, nullable: bool = False) -> sa.Column:
    return sa.Column(name, mysql.DATETIME(fsp=6), nullable=nullable)


def _fk(column: str, target: str, name: str, nullable: bool = False, **kw: object) -> sa.Column:
    return sa.Column(
        column, sa.BigInteger(), sa.ForeignKey(target, name=name), nullable=nullable, **kw
    )


def upgrade() -> None:
    op.create_table(
        "settlement_statement",
        sa.Column("id", sa.BigInteger(), primary_key=True, autoincrement=True),
        sa.Column("accommodation_id", sa.BigInteger(), nullable=False),
        sa.Column("host_id", sa.BigInteger(), nullable=False),
        sa.Column("target_month", sa.Date(), nullable=False),
        sa.Column("status", sa.String(20), nullable=False),
        sa.Column("line_total", sa.BigInteger(), nullable=False),
        sa.Column("adjustment_total", sa.BigInteger(), nullable=False),
        sa.Column("total_amount", sa.BigInteger(), nullable=False),
        sa.Column("payout_due_date", sa.Date(), nullable=False),
        _ts("confirmed_at", nullable=True),
        sa.Column("confirmed_by", sa.String(64), nullable=True),
        sa.Column("confirm_override_reason", sa.String(500), nullable=True),
        sa.Column("version", sa.Integer(), nullable=False),
        _ts("created_at"),
        _ts("updated_at"),
        sa.UniqueConstraint(
            "accommodation_id", "host_id", "target_month", name="uq_settlement_statement_key"
        ),
        sa.CheckConstraint(_in("status", STATUSES), name="ck_settlement_statement_status"),
        sa.CheckConstraint(
            "total_amount = line_total + adjustment_total", name="ck_settlement_statement_total"
        ),
        sa.CheckConstraint("DAYOFMONTH(target_month) = 1", name="ck_settlement_statement_month"),
        sa.CheckConstraint("version >= 1", name="ck_settlement_statement_version"),
        sa.CheckConstraint(
            "status = 'DRAFT' OR (confirmed_at IS NOT NULL AND confirmed_by IS NOT NULL)",
            name="ck_settlement_statement_confirmed",
        ),
        mysql_engine="InnoDB",
    )
    op.create_index(
        "ix_settlement_statement_month_status", "settlement_statement", ["target_month", "status"]
    )
    op.create_index(
        "ix_settlement_statement_host_month", "settlement_statement", ["host_id", "target_month"]
    )

    op.create_table(
        "settlement_line_item",
        sa.Column("id", sa.BigInteger(), primary_key=True, autoincrement=True),
        _fk("statement_id", "settlement_statement.id", "fk_line_item_statement"),
        _fk(
            "source_transaction_id",
            "source_transaction.id",
            "fk_line_item_source_transaction",
            unique=True,
        ),
        sa.Column("reservation_id", sa.BigInteger(), nullable=False),
        sa.Column("payment_id", sa.BigInteger(), nullable=False),
        sa.Column("check_out_date", sa.Date(), nullable=False),
        sa.Column("paid_amount", sa.Integer(), nullable=False),
        sa.Column("refund_amount_total", sa.Integer(), nullable=False),
        sa.Column("backfilled_refund_amount", sa.Integer(), nullable=False),
        sa.Column("applied_rate_basis_points", sa.Integer(), nullable=False),
        _fk("applied_rate_version_id", "commission_rate_version.id", "fk_line_item_rate_version"),
        sa.Column("commission", sa.Integer(), nullable=False),
        sa.Column("payout_amount", sa.Integer(), nullable=False),
        _ts("created_at"),
        _ts("updated_at"),
        sa.CheckConstraint("paid_amount >= 0", name="ck_line_item_paid"),
        sa.CheckConstraint(
            "refund_amount_total >= 0 AND refund_amount_total <= paid_amount",
            name="ck_line_item_refund",
        ),
        sa.CheckConstraint(
            "backfilled_refund_amount >= 0 AND backfilled_refund_amount <= refund_amount_total",
            name="ck_line_item_backfilled",
        ),
        sa.CheckConstraint(
            "applied_rate_basis_points >= 0 AND applied_rate_basis_points <= 9999",
            name="ck_line_item_rate",
        ),
        sa.CheckConstraint("commission >= 0 AND payout_amount >= 0", name="ck_line_item_amounts"),
        sa.CheckConstraint(
            "payout_amount = paid_amount - refund_amount_total - commission",
            name="ck_line_item_payout",
        ),
        mysql_engine="InnoDB",
    )
    op.create_index("ix_line_item_statement", "settlement_line_item", ["statement_id"])

    op.create_table(
        "settlement_adjustment",
        sa.Column("id", sa.BigInteger(), primary_key=True, autoincrement=True),
        _fk("statement_id", "settlement_statement.id", "fk_adjustment_statement"),
        sa.Column("adjustment_type", sa.String(20), nullable=False),
        sa.Column("source_type", sa.String(12), nullable=False),
        sa.Column("source_id", sa.String(64), nullable=False),
        _fk(
            "source_transaction_id",
            "source_transaction.id",
            "fk_adjustment_source_transaction",
            nullable=True,
        ),
        sa.Column("amount", sa.BigInteger(), nullable=False),
        sa.Column("previous_payout_amount", sa.BigInteger(), nullable=True),
        sa.Column("recalculated_payout_amount", sa.BigInteger(), nullable=True),
        _fk(
            "origin_statement_id",
            "settlement_statement.id",
            "fk_adjustment_origin_statement",
            nullable=True,
        ),
        sa.Column("reason", sa.String(500), nullable=False),
        _ts("created_at"),
        sa.Column("created_by", sa.String(64), nullable=False),
        sa.UniqueConstraint("source_type", "source_id", name="uq_adjustment_source"),
        sa.CheckConstraint(
            _in("adjustment_type", ("REFUND", "LATE_TRANSACTION", "DISPUTE", "CARRYOVER")),
            name="ck_adjustment_type",
        ),
        sa.CheckConstraint(
            _in("source_type", ("REFUND", "TRANSACTION", "DISPUTE")),
            name="ck_adjustment_source_type",
        ),
        sa.CheckConstraint(
            "source_type = 'DISPUTE' OR (source_transaction_id IS NOT NULL "
            "AND previous_payout_amount IS NOT NULL AND recalculated_payout_amount IS NOT NULL "
            "AND amount = recalculated_payout_amount - previous_payout_amount)",
            name="ck_adjustment_payout_delta",
        ),
        mysql_engine="InnoDB",
    )
    op.create_index("ix_adjustment_statement", "settlement_adjustment", ["statement_id"])
    op.create_index(
        "ix_adjustment_source_transaction", "settlement_adjustment", ["source_transaction_id"]
    )

    op.create_table(
        "carryover_adjustment",
        sa.Column("id", sa.BigInteger(), primary_key=True, autoincrement=True),
        sa.Column("accommodation_id", sa.BigInteger(), nullable=False),
        sa.Column("host_id", sa.BigInteger(), nullable=False),
        sa.Column("source_type", sa.String(12), nullable=False),
        sa.Column("source_id", sa.String(64), nullable=False),
        _fk("source_transaction_id", "source_transaction.id", "fk_carryover_source_transaction"),
        sa.Column("amount", sa.BigInteger(), nullable=False),
        sa.Column("previous_payout_amount", sa.BigInteger(), nullable=False),
        sa.Column("recalculated_payout_amount", sa.BigInteger(), nullable=False),
        _fk("origin_statement_id", "settlement_statement.id", "fk_carryover_origin_statement"),
        sa.Column("reason", sa.String(500), nullable=False),
        sa.Column("status", sa.String(10), nullable=False),
        _fk(
            "applied_statement_id",
            "settlement_statement.id",
            "fk_carryover_applied_statement",
            nullable=True,
        ),
        _fk(
            "applied_adjustment_id",
            "settlement_adjustment.id",
            "fk_carryover_applied_adjustment",
            nullable=True,
        ),
        _ts("created_at"),
        _ts("applied_at", nullable=True),
        sa.UniqueConstraint("source_type", "source_id", name="uq_carryover_source"),
        sa.CheckConstraint(
            _in("source_type", ("REFUND", "TRANSACTION")), name="ck_carryover_source_type"
        ),
        sa.CheckConstraint(_in("status", ("PENDING", "APPLIED")), name="ck_carryover_status"),
        sa.CheckConstraint(
            "amount = recalculated_payout_amount - previous_payout_amount",
            name="ck_carryover_payout_delta",
        ),
        sa.CheckConstraint(
            "status = 'PENDING' OR (applied_statement_id IS NOT NULL "
            "AND applied_adjustment_id IS NOT NULL AND applied_at IS NOT NULL)",
            name="ck_carryover_applied",
        ),
        mysql_engine="InnoDB",
    )
    op.create_index(
        "ix_carryover_key_status", "carryover_adjustment", ["accommodation_id", "host_id", "status"]
    )
    op.create_index(
        "ix_carryover_source_transaction", "carryover_adjustment", ["source_transaction_id"]
    )

    op.create_table(
        "refund_reflection",
        _fk(
            "source_refund_id",
            "source_refund.id",
            "fk_reflection_source_refund",
            primary_key=True,
            autoincrement=False,
        ),
        sa.Column("refund_id", sa.BigInteger(), nullable=False),
        sa.Column("source_transaction_id", sa.BigInteger(), nullable=False),
        _fk("line_item_id", "settlement_line_item.id", "fk_reflection_line_item", nullable=True),
        sa.Column("adjustment_key", sa.String(80), nullable=True),
        _ts("reflected_at"),
        sa.CheckConstraint(
            "(line_item_id IS NULL) <> (adjustment_key IS NULL)", name="ck_reflection_target"
        ),
        mysql_engine="InnoDB",
    )
    op.create_index(
        "ix_reflection_source_transaction", "refund_reflection", ["source_transaction_id"]
    )
    op.create_index("ix_reflection_line_item", "refund_reflection", ["line_item_id"])

    op.create_table(
        "statement_status_history",
        sa.Column("id", sa.BigInteger(), primary_key=True, autoincrement=True),
        _fk("statement_id", "settlement_statement.id", "fk_history_statement"),
        sa.Column("from_status", sa.String(20), nullable=True),
        sa.Column("to_status", sa.String(20), nullable=False),
        sa.Column("total_amount_at_change", sa.BigInteger(), nullable=False),
        sa.Column("actor_type", sa.String(10), nullable=False),
        sa.Column("actor_id", sa.String(64), nullable=False),
        sa.Column("cause", sa.String(12), nullable=False),
        sa.Column("reason", sa.String(500), nullable=True),
        sa.Column("warnings", mysql.JSON(), nullable=True),
        _ts("changed_at"),
        sa.CheckConstraint(
            "from_status IS NULL OR " + _in("from_status", STATUSES), name="ck_history_from_status"
        ),
        sa.CheckConstraint(_in("to_status", STATUSES), name="ck_history_to_status"),
        sa.CheckConstraint(_in("actor_type", ("ADMIN", "SYSTEM")), name="ck_history_actor_type"),
        sa.CheckConstraint(
            _in("cause", ("CREATED", "CONFIRMED", "ADJUSTED", "PAID", "RECOVERED")),
            name="ck_history_cause",
        ),
        mysql_engine="InnoDB",
    )
    op.create_index(
        "ix_history_statement", "statement_status_history", ["statement_id", "changed_at"]
    )

    op.create_table(
        "payout_record",
        sa.Column("id", sa.BigInteger(), primary_key=True, autoincrement=True),
        _fk("statement_id", "settlement_statement.id", "fk_payout_record_statement", unique=True),
        sa.Column("record_type", sa.String(10), nullable=False),
        sa.Column("processed_amount", sa.BigInteger(), nullable=False),
        _ts("recorded_at"),
        sa.Column("recorded_by", sa.String(64), nullable=False),
        sa.Column("memo", sa.String(500), nullable=True),
        sa.CheckConstraint(_in("record_type", ("PAID", "RECOVERED")), name="ck_payout_record_type"),
        mysql_engine="InnoDB",
    )

    op.create_table(
        "statement_generation_run",
        sa.Column("target_month", sa.Date(), primary_key=True),
        sa.Column("status", sa.String(10), nullable=False),
        _ts("started_at"),
        _ts("completed_at", nullable=True),
        sa.Column("statements_created", sa.Integer(), nullable=False),
        sa.Column("statements_refreshed", sa.Integer(), nullable=False),
        sa.Column("attempts", sa.Integer(), nullable=False),
        sa.Column("triggered_by", sa.String(64), nullable=False),
        sa.CheckConstraint(
            _in("status", ("RUNNING", "COMPLETED")), name="ck_generation_run_status"
        ),
        mysql_engine="InnoDB",
    )

    op.bulk_insert(
        sa.table("settlement_lock", sa.column("name", sa.String(64))), [{"name": "statement_jobs"}]
    )


def downgrade() -> None:
    """개발 중 되돌리기용입니다. 운영 절차로 쓰지 않습니다(U8 reliability-design 6절과 같음)."""
    for table in (
        "refund_reflection",
        "carryover_adjustment",
        "settlement_adjustment",
        "payout_record",
        "statement_status_history",
        "settlement_line_item",
        "statement_generation_run",
        "settlement_statement",
    ):
        op.drop_table(table)
    op.execute("DELETE FROM settlement_lock WHERE name = 'statement_jobs'")
