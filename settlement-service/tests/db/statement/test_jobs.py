"""정산서 주기 작업 (BR3.1, BR5.5, NFR3.10). 작업 함수를 직접 부릅니다(주기 최소 60초). 실제 MySQL이 필요합니다."""

from __future__ import annotations

import asyncio
import time
from datetime import UTC, date, datetime
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import func, select

from settlement.config import DB_URL_ENV, JWT_PUBLIC_KEYS_DIR_ENV
from settlement.startup import create_app
from settlement.statement.jobs import StatementScheduler, run_jobs
from settlement.statement.jobs_lock import statement_job_lock
from settlement.statement.models import SettlementStatement, StatementGenerationRun
from settlement.statement.settings import StatementSettings

pytestmark = pytest.mark.db

STARTED = StatementSettings(
    operation_started_at=datetime(2025, 9, 30, 15, tzinfo=UTC)
)  # 운영 시작 2025-10


def test_run_jobs_generates_every_pending_month_then_reflects(db_engine, factory, tx) -> None:
    tx(check_out=date(2025, 10, 5))
    tx(check_out=date(2025, 12, 5))
    result = run_jobs(db_engine, factory, STARTED)
    months_done = [g.target_month for g in result.generations]
    assert months_done[:3] == [date(2025, 10, 1), date(2025, 11, 1), date(2025, 12, 1)]
    assert all(g.completed for g in result.generations)
    assert result.reflection is not None
    with factory() as session:
        assert session.scalar(select(func.count()).select_from(SettlementStatement)) == 2
        done = session.scalar(
            select(func.count())
            .select_from(StatementGenerationRun)
            .where(StatementGenerationRun.status == "COMPLETED")
        )
    again = run_jobs(db_engine, factory, STARTED)
    assert again.generations == []  # 이미 끝난 달은 다시 만들지 않음
    assert done == len(result.generations)


def test_run_jobs_skips_when_lock_is_busy(db_engine, factory) -> None:
    with statement_job_lock(db_engine):
        started = time.monotonic()
        result = run_jobs(db_engine, factory, STARTED)
    assert result.skipped == "busy"
    assert 4.5 <= time.monotonic() - started < 10


def test_scheduler_skips_overlapping_tick_and_stops(db_engine, factory) -> None:
    scheduler = StatementScheduler(db_engine, factory, STARTED)
    scheduler._running.acquire()  # noqa: SLF001  앞 실행이 진행 중인 상태
    try:
        assert scheduler.tick() is None
    finally:
        scheduler._running.release()  # noqa: SLF001
    assert scheduler.tick() is not None

    async def lifecycle() -> bool:
        scheduler.start()
        await asyncio.sleep(0.2)
        return await scheduler.stop(timeout=10)

    assert asyncio.run(lifecycle()) is True


def test_app_runs_statement_jobs_only_when_enabled(
    settlement_db_url: str, public_key_dir: Path, factory, tx
) -> None:
    tx(check_out=date(2025, 10, 5))
    base = {DB_URL_ENV: settlement_db_url, JWT_PUBLIC_KEYS_DIR_ENV: str(public_key_dir)}
    with TestClient(create_app({**base, "SETTLEMENT_STATEMENT_JOBS_ENABLED": "false"})):
        time.sleep(0.5)
    with factory() as session:
        assert session.scalar(select(func.count()).select_from(SettlementStatement)) == 0
    env = {
        **base,
        "SETTLEMENT_STATEMENT_JOBS_ENABLED": "true",
        "SETTLEMENT_STATEMENT_JOBS_INTERVAL_SECONDS": "60",
    }
    with TestClient(create_app(env)):
        deadline = time.monotonic() + 15
        while time.monotonic() < deadline:
            with factory() as session:
                if session.scalar(select(func.count()).select_from(SettlementStatement)):
                    break
            time.sleep(0.2)
    with factory() as session:
        assert session.scalar(select(func.count()).select_from(SettlementStatement)) == 1


def test_command_line_generate_and_reflect(
    monkeypatch, settlement_db_url, public_key_dir, factory, tx, capsys
) -> None:
    from settlement.statement.__main__ import main

    tx(check_out=date(2025, 10, 5))
    monkeypatch.setenv(DB_URL_ENV, settlement_db_url)
    monkeypatch.setenv(JWT_PUBLIC_KEYS_DIR_ENV, str(public_key_dir))
    assert main(["generate", "--month", "2025-10"]) == 0
    assert "created=1" in capsys.readouterr().out
    assert main(["reflect"]) == 0
    assert main(["generate", "--month", "2025-13"]) == 2
    assert main(["generate", "--month", "2099-01"]) == 2  # 끝나지 않은 달(API와 같은 검사)
    with statement_job_lock_for_cli(factory):
        assert main(["reflect"]) == 3


def statement_job_lock_for_cli(factory):  # noqa: ANN001, ANN201
    return statement_job_lock(factory.kw["bind"])
