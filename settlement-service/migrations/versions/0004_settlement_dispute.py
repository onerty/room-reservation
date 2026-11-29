"""settlement dispute tables

Revision ID: 0004
Revises: 0003
Create Date: 2026-11-29

정산 이의(U11) 표 2개(entities.md). upgrade는 만들기만 합니다(NFR5.7).
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op
from sqlalchemy.dialects import mysql

revision: str = "0004"
down_revision: str | None = "0003"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None

STATUSES = ("SUBMITTED", "APPROVED", "REJECTED")
ACTOR_TYPES = ("HOST", "ADMIN")

DECISION_FIELDS_CHECK = (
    "(status = 'SUBMITTED' AND decision_reason IS NULL AND adjustment_amount IS NULL "
    "AND adjustment_id IS NULL AND decided_at IS NULL AND decided_by IS NULL) OR "
    "(status = 'APPROVED' AND decision_reason IS NOT NULL AND adjustment_amount IS NOT NULL "
    "AND adjustment_amount <> 0 AND adjustment_id IS NOT NULL AND decided_at IS NOT NULL "
    "AND decided_by IS NOT NULL) OR "
    "(status = 'REJECTED' AND decision_reason IS NOT NULL AND adjustment_amount IS NULL "
    "AND adjustment_id IS NULL AND decided_at IS NOT NULL AND decided_by IS NOT NULL)"
)


def _in(column: str, values: tuple[str, ...]) -> str:
    return f"{column} IN ({', '.join(repr(value) for value in values)})"


def _ts(name: str, nullable: bool = False) -> sa.Column:
    return sa.Column(name, mysql.DATETIME(fsp=6), nullable=nullable)


def upgrade() -> None:
    op.create_table(
        "settlement_dispute",
        sa.Column("id", sa.BigInteger(), primary_key=True, autoincrement=True),
        sa.Column(
            "statement_id",
            sa.BigInteger(),
            sa.ForeignKey("settlement_statement.id", name="fk_dispute_statement"),
            nullable=False,
        ),
        sa.Column("host_id", sa.BigInteger(), nullable=False),
        sa.Column("content", sa.String(2000), nullable=False),
        sa.Column("status", sa.String(10), nullable=False),
        sa.Column("decision_reason", sa.String(500), nullable=True),
        sa.Column("adjustment_amount", sa.BigInteger(), nullable=True),
        sa.Column(
            "adjustment_id",
            sa.BigInteger(),
            sa.ForeignKey("settlement_adjustment.id", name="fk_dispute_adjustment"),
            nullable=True,
        ),
        _ts("submitted_at"),
        _ts("decided_at", nullable=True),
        sa.Column("decided_by", sa.String(64), nullable=True),
        sa.CheckConstraint(_in("status", STATUSES), name="ck_dispute_status"),
        sa.CheckConstraint(DECISION_FIELDS_CHECK, name="ck_dispute_decision_fields"),
    )
    op.create_index("ix_dispute_statement_status", "settlement_dispute", ["statement_id", "status"])
    op.create_index("ix_dispute_status_submitted", "settlement_dispute", ["status", "submitted_at"])
    op.create_table(
        "dispute_status_history",
        sa.Column("id", sa.BigInteger(), primary_key=True, autoincrement=True),
        sa.Column(
            "dispute_id",
            sa.BigInteger(),
            sa.ForeignKey("settlement_dispute.id", name="fk_dispute_history_dispute"),
            nullable=False,
        ),
        sa.Column("from_status", sa.String(10), nullable=True),
        sa.Column("to_status", sa.String(10), nullable=False),
        sa.Column("actor_type", sa.String(10), nullable=False),
        sa.Column("actor_id", sa.String(64), nullable=False),
        sa.Column("reason", sa.String(500), nullable=True),
        _ts("changed_at"),
        sa.CheckConstraint(
            "from_status IS NULL OR from_status = 'SUBMITTED'",
            name="ck_dispute_history_from_status",
        ),
        sa.CheckConstraint(_in("to_status", STATUSES), name="ck_dispute_history_to_status"),
        sa.CheckConstraint(_in("actor_type", ACTOR_TYPES), name="ck_dispute_history_actor_type"),
    )
    op.create_index(
        "ix_dispute_history_dispute", "dispute_status_history", ["dispute_id", "changed_at"]
    )


def downgrade() -> None:
    """개발 중 되돌리기용입니다. 운영 절차로 쓰지 않습니다(U10 0003과 같음)."""
    for table in ("dispute_status_history", "settlement_dispute"):
        op.drop_table(table)
