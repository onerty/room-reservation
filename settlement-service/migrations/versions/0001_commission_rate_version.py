"""commission_rate_version and settlement_lock

Revision ID: 0001
Revises:
Create Date: 2026-11-28

정산 전용 스키마의 첫 리비전입니다(U8).
- settlement_lock: 이름 붙은 잠금 행(scalability-design 1절). 행 commission_rate_registration을 넣습니다.
- commission_rate_version: 수수료율 버전(entities.md). 추가만 하는 표입니다(NFR5).

upgrade에는 표·컬럼 삭제, DELETE, TRUNCATE가 없습니다(NFR5.2).
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op
from sqlalchemy.dialects import mysql

revision: str = "0001"
down_revision: str | None = None
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    settlement_lock = op.create_table(
        "settlement_lock",
        sa.Column("name", sa.String(64), primary_key=True),
        mysql_engine="InnoDB",
    )
    op.create_table(
        "commission_rate_version",
        sa.Column("id", sa.BigInteger(), primary_key=True, autoincrement=True),
        sa.Column("rate_basis_points", sa.Integer(), nullable=False),
        sa.Column("effective_from", mysql.DATETIME(fsp=0), nullable=False),
        sa.Column("created_by", sa.String(64), nullable=False),
        sa.Column("created_at", mysql.DATETIME(fsp=6), nullable=False),
        sa.CheckConstraint(
            "rate_basis_points >= 0 AND rate_basis_points <= 9999",
            name="ck_commission_rate_version_rate_basis_points",
        ),
        sa.UniqueConstraint("effective_from", name="uq_commission_rate_version_effective_from"),
        mysql_engine="InnoDB",
    )
    op.bulk_insert(settlement_lock, [{"name": "commission_rate_registration"}])


def downgrade() -> None:
    """개발 중 되돌리기용입니다. 운영 절차로 쓰지 않습니다(reliability-design 6절)."""
    op.drop_table("commission_rate_version")
    op.drop_table("settlement_lock")
