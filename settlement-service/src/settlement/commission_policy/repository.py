"""수수료율 버전 저장소. 추가와 조회만 있고 수정·삭제 함수는 없습니다(BR2.1, NFR5.1)."""

from __future__ import annotations

from datetime import datetime

from sqlalchemy import Select, exists, func, select
from sqlalchemy.orm import Session

from settlement.commission_policy.models import CommissionRateVersion


def effective_at_statement(at: datetime) -> Select[tuple[CommissionRateVersion]]:
    """시각 at 이하 중 가장 늦은 버전 1건. 유일 인덱스로 범위 검색과 정렬을 함께 합니다(NFR1.1)."""
    return (
        select(CommissionRateVersion)
        .where(CommissionRateVersion.effective_from <= at)
        .order_by(CommissionRateVersion.effective_from.desc())
        .limit(1)
    )


class CommissionRateRepository:
    def __init__(self, session: Session) -> None:
        self._session = session

    def add(self, version: CommissionRateVersion) -> CommissionRateVersion:
        self._session.add(version)
        self._session.flush()
        return version

    def list_all(self) -> list[CommissionRateVersion]:
        statement = select(CommissionRateVersion).order_by(
            CommissionRateVersion.effective_from.desc()
        )
        return list(self._session.execute(statement).scalars())

    def count(self) -> int:
        return self._session.execute(
            select(func.count()).select_from(CommissionRateVersion)
        ).scalar_one()

    def exists_at(self, effective_from: datetime) -> bool:
        return self._session.execute(
            select(exists().where(CommissionRateVersion.effective_from == effective_from))
        ).scalar_one()

    def find_effective_at(self, at: datetime) -> CommissionRateVersion | None:
        return self._session.execute(effective_at_statement(at)).scalar_one_or_none()
