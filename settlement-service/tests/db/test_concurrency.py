"""등록 직렬화 (BR2.5, NFR3.1). 실제 MySQL에서 연결 2개로 겹치게 실행합니다.

첫 등록이 잠금 행을 잡은 직후 1초 멈추게 하고, 그 사이 두 번째 등록을 시작합니다.
두 번째 등록은 잠금에서 기다렸다가 첫 등록의 커밋 결과를 보고 판단해야 합니다.
"""

from __future__ import annotations

import threading
import time
from collections.abc import Iterator
from concurrent.futures import ThreadPoolExecutor
from datetime import UTC, datetime
from typing import Any

import pytest
from sqlalchemy import event, func, select
from sqlalchemy.engine import Engine

from settlement.commission_policy.models import CommissionRateVersion
from settlement.commission_policy.rate import CommissionRate
from settlement.commission_policy.service import (
    ALREADY_EFFECTIVE,
    DUPLICATE_EFFECTIVE_FROM,
    RegistrationConflict,
    register_rate_version,
)

pytestmark = pytest.mark.db

HOLD_SECONDS = 1.0


@pytest.fixture
def first_lock_holder(db_engine: Engine) -> Iterator[threading.Event]:
    """처음 잠금 행을 잡은 등록만 잠금을 쥔 채 잠시 멈춥니다."""
    locked = threading.Event()
    guard = threading.Lock()

    def hold(_conn: Any, _cursor: Any, statement: str, *_args: Any) -> None:
        if "FOR UPDATE" not in statement:
            return
        with guard:
            if locked.is_set():
                return
            locked.set()
        time.sleep(HOLD_SECONDS)

    event.listen(db_engine, "after_cursor_execute", hold)
    yield locked
    event.remove(db_engine, "after_cursor_execute", hold)


def _attempt(session_factory: Any, effective_from: datetime, rate: str) -> tuple[str, float]:
    started = time.monotonic()
    with session_factory() as session:
        try:
            register_rate_version(
                session,
                rate=CommissionRate.parse(rate),
                effective_from=effective_from,
                created_by="admin-concurrent",
            )
            session.commit()
            outcome = "created"
        except RegistrationConflict as conflict:
            session.rollback()
            outcome = conflict.code
    return outcome, time.monotonic() - started


def _run_overlapping(
    session_factory: Any, locked: threading.Event, first: datetime, second: datetime
) -> tuple[tuple[str, float], tuple[str, float]]:
    with ThreadPoolExecutor(max_workers=2) as pool:
        first_future = pool.submit(_attempt, session_factory, first, "10")
        assert locked.wait(timeout=10), "첫 등록이 잠금 행을 잡지 못했습니다"
        second_future = pool.submit(_attempt, session_factory, second, "12")
        return first_future.result(timeout=60), second_future.result(timeout=60)


def _count(session_factory: Any) -> int:
    with session_factory() as session:
        return session.execute(select(func.count()).select_from(CommissionRateVersion)).scalar_one()


def test_two_first_versions_in_the_past_only_one_wins(
    session_factory: Any, first_lock_holder: threading.Event
) -> None:
    first, second = _run_overlapping(
        session_factory,
        first_lock_holder,
        datetime(2001, 1, 1, tzinfo=UTC),
        datetime(2002, 1, 1, tzinfo=UTC),
    )
    assert first[0] == "created"
    assert second[0] == ALREADY_EFFECTIVE
    assert second[1] >= HOLD_SECONDS * 0.5  # 두 번째 등록이 잠금에서 기다렸음
    assert _count(session_factory) == 1


def test_same_future_time_twice_only_one_saved(
    session_factory: Any, first_lock_holder: threading.Event
) -> None:
    moment = datetime(2090, 1, 1, tzinfo=UTC)
    first, second = _run_overlapping(session_factory, first_lock_holder, moment, moment)
    assert first[0] == "created"
    assert second[0] == DUPLICATE_EFFECTIVE_FROM
    assert _count(session_factory) == 1
