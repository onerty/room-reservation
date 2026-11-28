"""수수료율 정책 업무 로직 (FR12.1~FR12.3, BR2.2~BR3.2, NFR3.3, NFR3.4). 실제 MySQL이 필요합니다."""

from __future__ import annotations

from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from sqlalchemy import event, func, select
from sqlalchemy.exc import DBAPIError
from sqlalchemy.orm import Session

from settlement.commission_policy.models import CommissionRateVersion
from settlement.commission_policy.rate import CommissionRate
from settlement.commission_policy.service import (
    ALREADY_EFFECTIVE,
    DUPLICATE_EFFECTIVE_FROM,
    NoEffectiveRate,
    RegistrationConflict,
    effective_rate_at,
    list_rate_versions,
    register_rate_version,
)
from settlement.db import db_utc_now

pytestmark = pytest.mark.db

FUTURE_OCT_1 = datetime(2090, 10, 1, tzinfo=UTC)
FUTURE_NOV_1 = datetime(2090, 11, 1, tzinfo=UTC)
PAST = datetime(2001, 1, 1, tzinfo=UTC)


def _register(session: Session, rate: str, effective_from: datetime, by: str = "admin-1") -> Any:
    version = register_rate_version(
        session, rate=CommissionRate.parse(rate), effective_from=effective_from, created_by=by
    )
    session.commit()
    return version


def _count(session_factory: Any) -> int:
    with session_factory() as session:
        return session.execute(select(func.count()).select_from(CommissionRateVersion)).scalar_one()


def test_fr12_2_example_returns_rate_effective_at_that_time(db_session: Session) -> None:
    october = _register(db_session, "10", FUTURE_OCT_1)
    _register(db_session, "12", FUTURE_NOV_1)
    found = effective_rate_at(db_session, datetime(2090, 10, 15, tzinfo=UTC))
    assert found.version_id == october.id
    assert str(found.rate) == "10.00"
    assert found.effective_from == FUTURE_OCT_1
    assert str(effective_rate_at(db_session, FUTURE_NOV_1).rate) == "12.00"  # 경계 포함


def test_registration_records_creator_and_db_time(db_session: Session) -> None:
    before = db_utc_now(db_session)
    db_session.commit()
    version = _register(db_session, "10.50", FUTURE_OCT_1, by="admin-7")
    assert version.rate_basis_points == 1050
    assert version.created_by == "admin-7"
    assert version.created_at.tzinfo is UTC
    assert before <= version.created_at < before + timedelta(minutes=1)
    assert [v.id for v in list_rate_versions(db_session)] == [version.id]


def test_first_version_may_start_in_the_past(db_session: Session) -> None:
    version = _register(db_session, "9.9", PAST)
    assert version.effective_from == PAST
    assert effective_rate_at(db_session, datetime(2026, 1, 1, tzinfo=UTC)).version_id == version.id


def test_past_or_current_time_rejected_once_a_version_exists(db_session: Session) -> None:
    _register(db_session, "10", PAST)
    with pytest.raises(RegistrationConflict) as past:
        _register(db_session, "11", datetime(2002, 1, 1, tzinfo=UTC))
    assert past.value.code == ALREADY_EFFECTIVE
    db_session.rollback()
    now = db_utc_now(db_session).replace(microsecond=0)
    db_session.rollback()
    with pytest.raises(RegistrationConflict) as current:
        _register(db_session, "11", now)
    assert current.value.code == ALREADY_EFFECTIVE


def test_same_future_time_rejected_as_duplicate(db_session: Session) -> None:
    _register(db_session, "10", FUTURE_OCT_1)
    with pytest.raises(RegistrationConflict) as info:
        _register(db_session, "12", FUTURE_OCT_1)
    assert info.value.code == DUPLICATE_EFFECTIVE_FROM


def test_past_and_duplicate_together_reports_already_effective(db_session: Session) -> None:
    _register(db_session, "10", PAST)
    with pytest.raises(RegistrationConflict) as info:
        _register(db_session, "10", PAST)
    assert info.value.code == ALREADY_EFFECTIVE


def test_no_versions_raises_no_effective_rate(db_session: Session) -> None:
    with pytest.raises(NoEffectiveRate):
        effective_rate_at(db_session, datetime(2026, 10, 15, tzinfo=UTC))


def test_time_before_first_version_raises_no_effective_rate(db_session: Session) -> None:
    _register(db_session, "10", FUTURE_OCT_1)
    with pytest.raises(NoEffectiveRate):
        effective_rate_at(db_session, FUTURE_OCT_1 - timedelta(seconds=1))


def test_naive_times_are_programming_errors(db_session: Session) -> None:
    with pytest.raises(ValueError):
        effective_rate_at(db_session, datetime(2026, 10, 15))
    with pytest.raises(ValueError):
        register_rate_version(
            db_session,
            rate=CommissionRate(1000),
            effective_from=datetime(2090, 1, 1),
            created_by="admin-1",
        )


def test_failure_before_save_leaves_nothing(db_session: Session, session_factory: Any) -> None:
    def fail(*_args: Any) -> None:
        raise RuntimeError("저장 직전 오류 주입")

    event.listen(db_session, "before_flush", fail)
    try:
        with pytest.raises(RuntimeError):
            register_rate_version(
                db_session,
                rate=CommissionRate(1000),
                effective_from=FUTURE_OCT_1,
                created_by="admin-1",
            )
    finally:
        event.remove(db_session, "before_flush", fail)
    db_session.rollback()
    assert _count(session_factory) == 0


def test_closed_connection_is_db_error_not_no_effective_rate(db_session: Session) -> None:
    connection = db_session.connection()
    connection.connection.dbapi_connection.close()  # 연결이 끊긴 상황
    with pytest.raises(DBAPIError) as info:
        effective_rate_at(db_session, datetime(2026, 10, 15, tzinfo=UTC))
    assert not isinstance(info.value, NoEffectiveRate)
