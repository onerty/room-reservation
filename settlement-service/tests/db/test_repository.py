"""저장소 (BR3.1, NFR1.1). 실제 MySQL이 필요합니다."""

from __future__ import annotations

from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from sqlalchemy import event
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session

from settlement.commission_policy.models import CommissionRateVersion
from settlement.commission_policy.repository import (
    CommissionRateRepository,
    effective_at_statement,
)

pytestmark = pytest.mark.db

CREATED = datetime(2026, 9, 1, tzinfo=UTC)
OCT_1 = datetime(2026, 10, 1, tzinfo=UTC)
NOV_1 = datetime(2026, 11, 1, tzinfo=UTC)


def _add(repo: CommissionRateRepository, basis_points: int, effective_from: datetime) -> int:
    version = repo.add(
        CommissionRateVersion(
            rate_basis_points=basis_points,
            effective_from=effective_from,
            created_by="admin-1",
            created_at=CREATED,
        )
    )
    return version.id


def test_add_and_list_in_effective_from_descending_order(db_session: Session) -> None:
    repo = CommissionRateRepository(db_session)
    first = _add(repo, 1000, OCT_1)
    second = _add(repo, 1200, NOV_1)
    third = _add(repo, 900, datetime(2026, 10, 15, tzinfo=UTC))
    assert first > 0
    assert [version.id for version in repo.list_all()] == [second, third, first]
    assert repo.count() == 3
    assert repo.exists_at(NOV_1) is True
    assert repo.exists_at(NOV_1 + timedelta(seconds=1)) is False


def test_find_effective_at_includes_boundary(db_session: Session) -> None:
    repo = CommissionRateRepository(db_session)
    first = _add(repo, 1000, OCT_1)
    second = _add(repo, 1200, NOV_1)
    at_boundary = repo.find_effective_at(NOV_1)
    just_before = repo.find_effective_at(NOV_1 - timedelta(seconds=1))
    assert at_boundary is not None and at_boundary.id == second
    assert just_before is not None and just_before.id == first


def test_find_effective_at_before_first_version_returns_none(db_session: Session) -> None:
    repo = CommissionRateRepository(db_session)
    _add(repo, 1000, OCT_1)
    assert repo.find_effective_at(OCT_1 - timedelta(microseconds=1)) is None
    assert (
        CommissionRateRepository(db_session).find_effective_at(datetime(2001, 1, 1, tzinfo=UTC))
        is None
    )


def test_find_effective_at_issues_exactly_one_query(db_engine: Engine, db_session: Session) -> None:
    repo = CommissionRateRepository(db_session)
    _add(repo, 1000, OCT_1)
    db_session.commit()
    statements: list[str] = []

    def count(_conn: Any, _cursor: Any, statement: str, *_args: Any) -> None:
        statements.append(statement)

    event.listen(db_engine, "before_cursor_execute", count)
    try:
        found = repo.find_effective_at(datetime(2026, 10, 15, tzinfo=UTC))
    finally:
        event.remove(db_engine, "before_cursor_execute", count)
    assert found is not None
    assert len(statements) == 1, statements


def test_effective_at_query_uses_unique_index(db_session: Session) -> None:
    repo = CommissionRateRepository(db_session)
    for day in range(200):
        _add(repo, 1000 + day, datetime(2020, 1, 1, tzinfo=UTC) + timedelta(days=day))
    db_session.commit()
    at = datetime(2020, 4, 1, tzinfo=UTC)
    compiled = effective_at_statement(at).compile(dialect=db_session.get_bind().dialect)
    params = {
        name: value.astimezone(UTC).replace(tzinfo=None) if isinstance(value, datetime) else value
        for name, value in compiled.params.items()
    }
    plan = (
        db_session.connection()
        .exec_driver_sql(f"EXPLAIN {compiled}", params)  # noqa: S608  ORM이 만든 질의를 그대로 EXPLAIN
        .mappings()
        .all()
    )
    assert len(plan) == 1
    assert plan[0]["key"] == "uq_commission_rate_version_effective_from"
