"""정산서 주기 작업 (BR3.1, BR5.5, BR9.1, NFR3.10, scalability-design 1절).

- 끝난 달 중 생성 실행이 COMPLETED가 아닌 달을 이른 달부터 생성하고, 이어서 확정 후 반영 작업을 합니다.
- 작업은 전용 연결의 작업 잠금 안에서 실행합니다. 같은 프로세스 안에서 겹치면 건너뜁니다.
"""

from __future__ import annotations

import asyncio
import contextlib
import logging
import threading
from dataclasses import dataclass, field
from datetime import date

from sqlalchemy import select
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session, sessionmaker

from settlement.db import db_utc_now
from settlement.statement import months
from settlement.statement.aggregate import SYSTEM, Actor
from settlement.statement.generation import GenerationResult, generate_month, lower_bound_month
from settlement.statement.jobs_lock import JobsBusy, LockLost, statement_job_lock
from settlement.statement.models import StatementGenerationRun
from settlement.statement.reflection import ReflectionResult, run_reflection
from settlement.statement.settings import StatementSettings

logger = logging.getLogger("settlement.statement")
SHUTDOWN_WAIT_SECONDS = 30.0


@dataclass
class TickResult:
    generations: list[GenerationResult] = field(default_factory=list)
    reflection: ReflectionResult | None = None
    skipped: str | None = None


def pending_months(session: Session, settings: StatementSettings) -> list[date]:
    """끝난 달 중 생성 실행이 COMPLETED가 아닌 달(하한부터, BR3.1)."""
    lower = lower_bound_month(session, settings)
    if lower is None:
        return []
    now = db_utc_now(session)
    last = months.month_start(months.kst_date(now))
    candidates = [m for m in months.months_between(lower, last) if months.is_completed(m, now)]
    done = set(
        session.scalars(
            select(StatementGenerationRun.target_month).where(
                StatementGenerationRun.status == "COMPLETED"
            )
        )
    )
    return [m for m in candidates if m not in done]


def run_jobs(
    engine: Engine,
    factory: sessionmaker[Session],
    settings: StatementSettings,
    actor: Actor = SYSTEM,
) -> TickResult:
    """작업 잠금을 잡고 생성(밀린 달 모두)과 반영 작업을 한 번 실행합니다."""
    result = TickResult()
    try:
        with statement_job_lock(engine) as lock:
            with factory() as session:
                months_to_generate = pending_months(session, settings)
            for target_month in months_to_generate:
                result.generations.append(generate_month(factory, lock, target_month, actor))
            result.reflection = run_reflection(factory, lock, settings, actor)
    except JobsBusy:
        logger.info("statement_jobs.skipped reason=busy")
        result.skipped = "busy"
    except LockLost:
        logger.error("statement_jobs.lock_lost")
        result.skipped = "lock_lost"
    return result


class StatementScheduler:
    def __init__(
        self, engine: Engine, factory: sessionmaker[Session], settings: StatementSettings
    ) -> None:
        self._engine = engine
        self._factory = factory
        self._settings = settings
        self._running = threading.Lock()
        self._stop = threading.Event()
        self._wake = asyncio.Event()
        self._task: asyncio.Task[None] | None = None

    def tick(self) -> TickResult | None:
        if not self._running.acquire(blocking=False):
            logger.info("statement_jobs.skipped reason=already_running")
            return None
        try:
            return run_jobs(self._engine, self._factory, self._settings)
        except Exception as error:  # 다음 주기에 다시 합니다.
            logger.error("statement.failed stage=jobs error=%s", type(error).__name__)
            return None
        finally:
            self._running.release()

    async def _loop(self) -> None:
        while not self._stop.is_set():
            await asyncio.to_thread(self.tick)
            with contextlib.suppress(TimeoutError):
                await asyncio.wait_for(self._wake.wait(), timeout=self._settings.interval_seconds)

    def start(self) -> None:
        self._task = asyncio.get_running_loop().create_task(self._loop())

    async def stop(self, timeout: float = SHUTDOWN_WAIT_SECONDS) -> bool:
        self._stop.set()
        self._wake.set()
        if self._task is None:
            return True
        try:
            await asyncio.wait_for(asyncio.shield(self._task), timeout=timeout)
            return True
        except TimeoutError:
            logger.warning("statement_jobs.shutdown_timeout seconds=%s", timeout)
            return False
