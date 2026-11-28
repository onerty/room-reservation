"""`db` 테스트 공통 픽스처.

각 테스트의 앞뒤로 `commission_rate_version` 행을 지웁니다. 테스트 정리 코드이며 마이그레이션이 아닙니다.
`settlement_lock` 행은 유지합니다.
"""

from __future__ import annotations

from collections.abc import Iterator
from datetime import datetime
from typing import Any

import pytest
from sqlalchemy import delete
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session

from settlement.commission_policy.models import CommissionRateVersion
from settlement.db import create_session_factory


def _clear(engine: Engine) -> None:
    with Session(engine) as session:
        session.execute(delete(CommissionRateVersion))
        session.commit()


@pytest.fixture(autouse=True)
def clean_commission_rates(db_engine: Engine) -> Iterator[None]:
    _clear(db_engine)
    yield
    _clear(db_engine)


@pytest.fixture
def session_factory(db_engine: Engine) -> Any:
    return create_session_factory(db_engine)


@pytest.fixture
def db_session(session_factory: Any) -> Iterator[Session]:
    session = session_factory()
    try:
        yield session
    finally:
        session.rollback()
        session.close()


def insert_version(
    session: Session,
    *,
    basis_points: int,
    effective_from: datetime,
    created_at: datetime,
    created_by: str = "admin-seed",
) -> CommissionRateVersion:
    """서비스 검사를 거치지 않고 버전을 넣습니다(시험 데이터 준비용)."""
    version = CommissionRateVersion(
        rate_basis_points=basis_points,
        effective_from=effective_from,
        created_by=created_by,
        created_at=created_at,
    )
    session.add(version)
    session.commit()
    return version
