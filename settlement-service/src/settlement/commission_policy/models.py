"""수수료율 버전 표 (entities.md CommissionRateVersion, BR1.2, BR2.4, BR2.7, NFR1.1)."""

from __future__ import annotations

from datetime import datetime

from sqlalchemy import BigInteger, CheckConstraint, Integer, String, UniqueConstraint
from sqlalchemy.orm import Mapped, mapped_column

from settlement.db import Base, UtcDateTime

RATE_BASIS_POINTS_CHECK = "ck_commission_rate_version_rate_basis_points"
EFFECTIVE_FROM_UNIQUE = "uq_commission_rate_version_effective_from"


class CommissionRateVersion(Base):
    """기본 수수료율의 한 버전. 추가만 하고 수정·삭제하지 않습니다(BR2.1)."""

    __tablename__ = "commission_rate_version"
    __table_args__ = (
        CheckConstraint(
            "rate_basis_points >= 0 AND rate_basis_points <= 9999", name=RATE_BASIS_POINTS_CHECK
        ),
        # 유효 수수료율 조회의 범위 검색과 정렬도 이 유일 인덱스가 처리합니다(performance-design 1절).
        UniqueConstraint("effective_from", name=EFFECTIVE_FROM_UNIQUE),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    rate_basis_points: Mapped[int] = mapped_column(Integer, nullable=False)
    effective_from: Mapped[datetime] = mapped_column(UtcDateTime(fsp=0), nullable=False)
    created_by: Mapped[str] = mapped_column(String(64), nullable=False)
    created_at: Mapped[datetime] = mapped_column(UtcDateTime(fsp=6), nullable=False)
