"""${message}

Revision ID: ${up_revision}
Revises: ${down_revision | comma,n}
Create Date: ${create_date}

이미 적용된 리비전은 고치지 않습니다. upgrade에 표·컬럼 삭제, DELETE, TRUNCATE를 넣지 않습니다(NFR5.2).
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op
${imports if imports else ""}

revision: str = ${repr(up_revision)}
down_revision: str | None = ${repr(down_revision)}
branch_labels: str | Sequence[str] | None = ${repr(branch_labels)}
depends_on: str | Sequence[str] | None = ${repr(depends_on)}


def upgrade() -> None:
    ${upgrades if upgrades else "pass"}


def downgrade() -> None:
    """개발 중 되돌리기용입니다. 운영 절차로 쓰지 않습니다."""
    ${downgrades if downgrades else "pass"}
