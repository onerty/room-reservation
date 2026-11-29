"""`db` 테스트 공통 픽스처.

각 테스트의 앞뒤로 `commission_rate_version` 행을 지웁니다. 테스트 정리 코드이며 마이그레이션이 아닙니다.
`settlement_lock` 행은 유지합니다.
"""

from __future__ import annotations

from collections.abc import Iterator
from datetime import datetime
from typing import Any

import pytest
from sqlalchemy import delete, text
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session

from settlement.commission_policy.models import CommissionRateVersion
from settlement.db import create_session_factory

# U10 표는 U9 원천 거래·원천 환불과 수수료율 버전을 참조하므로 가장 먼저 지웁니다(참조하는 쪽부터).
# U11 이의 표는 정산서·조정을 참조하므로 그보다 먼저 지웁니다.
# settlement_lock의 statement_jobs 행은 지우지 않습니다.
_U10_TABLES = (
    "dispute_status_history",
    "settlement_dispute",
    "refund_reflection",
    "carryover_adjustment",
    "settlement_adjustment",
    "payout_record",
    "statement_status_history",
    "settlement_line_item",
    "statement_generation_run",
    "settlement_statement",
)

# U9 표는 수수료율 버전을 외래 키로 참조하므로 먼저 지웁니다(참조하는 쪽부터).
_U9_TABLES = (
    "quarantined_event",
    "attribution_review",
    "source_refund",
    "source_transaction",
    "processed_event",
    "outbox_gap",
    "unpaid_expiry",
    "reservation_status_history",
    "backfill_marker",
)


def _clear(engine: Engine) -> None:
    with Session(engine) as session:
        for table in (*_U10_TABLES, *_U9_TABLES):
            session.execute(text(f"DELETE FROM `{table}`"))  # noqa: S608  표 이름은 위 고정 목록
        session.execute(
            text(
                "UPDATE ingestion_state SET committed_position = 0, scanned_position = 0, last_run_at = NULL"
            )
        )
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
