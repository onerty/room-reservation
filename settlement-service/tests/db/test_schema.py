"""정산 전용 스키마 동작 (NFR3.6, BR1.2, BR2.4). 실제 MySQL이 필요합니다."""

from __future__ import annotations

from datetime import UTC, datetime, timedelta, timezone

import pytest
from alembic.autogenerate import compare_metadata
from alembic.migration import MigrationContext
from sqlalchemy import select, text
from sqlalchemy.engine import Engine
from sqlalchemy.exc import DBAPIError, IntegrityError, StatementError
from sqlalchemy.orm import Session

import settlement.dispute.models  # noqa: F401  U11 표도 등록합니다.
import settlement.source_ingestion.models  # noqa: F401  U9 표를 메타데이터에 등록합니다(모델 대 마이그레이션 비교).
import settlement.statement.models  # noqa: F401  U10 표도 등록합니다.
from settlement.commission_policy.models import CommissionRateVersion
from settlement.db import Base, SettlementLock

from .conftest import insert_version

pytestmark = pytest.mark.db

KST = timezone(timedelta(hours=9))
CREATED = datetime(2026, 11, 1, tzinfo=UTC)


def test_session_time_zone_is_utc(db_session: Session) -> None:
    assert db_session.execute(text("SELECT @@session.time_zone")).scalar_one() == "+00:00"


def test_kst_offset_value_is_stored_and_read_as_utc(db_session: Session) -> None:
    version = insert_version(
        db_session,
        basis_points=1050,
        effective_from=datetime(2026, 12, 1, 0, 0, 0, tzinfo=KST),
        created_at=CREATED,
    )
    raw = db_session.execute(
        text("SELECT effective_from FROM commission_rate_version WHERE id = :id"),
        {"id": version.id},
    ).scalar_one()
    assert raw == datetime(2026, 11, 30, 15, 0, 0)  # DB에는 시간대 없는 UTC 값
    db_session.expire_all()
    loaded = db_session.get(CommissionRateVersion, version.id)
    assert loaded is not None
    assert loaded.effective_from == datetime(2026, 11, 30, 15, 0, 0, tzinfo=UTC)
    assert loaded.effective_from.tzinfo is UTC


def test_naive_datetime_is_rejected(db_session: Session) -> None:
    db_session.add(
        CommissionRateVersion(
            rate_basis_points=1000,
            effective_from=datetime(2026, 12, 1),  # 시간대 없음
            created_by="admin-1",
            created_at=CREATED,
        )
    )
    with pytest.raises(StatementError) as info:
        db_session.flush()
    assert isinstance(info.value.orig, ValueError)


def test_check_constraint_rejects_10000_basis_points(db_session: Session) -> None:
    db_session.add(
        CommissionRateVersion(
            rate_basis_points=10000,
            effective_from=datetime(2026, 12, 1, tzinfo=UTC),
            created_by="admin-1",
            created_at=CREATED,
        )
    )
    with pytest.raises(DBAPIError) as info:
        db_session.flush()
    assert info.value.orig.args[0] == 3819  # ER_CHECK_CONSTRAINT_VIOLATED


def test_unique_constraint_on_effective_from(db_session: Session) -> None:
    moment = datetime(2026, 12, 1, tzinfo=UTC)
    insert_version(db_session, basis_points=1000, effective_from=moment, created_at=CREATED)
    db_session.add(
        CommissionRateVersion(
            rate_basis_points=1200, effective_from=moment, created_by="admin-2", created_at=CREATED
        )
    )
    with pytest.raises(IntegrityError) as info:
        db_session.flush()
    assert info.value.orig.args[0] == 1062
    assert "uq_commission_rate_version_effective_from" in str(info.value.orig)


def test_registration_lock_row_exists(db_session: Session) -> None:
    names = db_session.execute(select(SettlementLock.name)).scalars().all()
    assert "commission_rate_registration" in names


def test_migrated_schema_matches_models(db_engine: Engine) -> None:
    with db_engine.connect() as connection:
        context = MigrationContext.configure(connection)
        assert compare_metadata(context, Base.metadata) == []
