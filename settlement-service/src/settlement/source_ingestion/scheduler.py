"""주기 수집 (NFR7.29, scalability-design 1절).

- 수명 주기에서 띄우는 asyncio 작업이 동기 수집 함수를 작업 스레드에서 부릅니다.
- 같은 프로세스 안에서 앞 실행이 끝나지 않았으면 그 틱을 건너뜁니다.
- 종료할 때는 중단 신호를 보내고(실행은 사건마다 확인해 롤백), 최대 30초 기다립니다.
"""

from __future__ import annotations

import asyncio
import contextlib
import logging
import threading

from sqlalchemy.orm import Session, sessionmaker

from settlement.source_ingestion.ingest import IngestionAborted, run_once
from settlement.source_ingestion.settings import IngestionSettings

logger = logging.getLogger("settlement.source_ingestion")

SHUTDOWN_WAIT_SECONDS = 30.0


class IngestionScheduler:
    def __init__(self, session_factory: sessionmaker[Session], settings: IngestionSettings) -> None:
        self._factory = session_factory
        self._settings = settings
        self._running = threading.Lock()
        self._stop = threading.Event()
        self._wake = asyncio.Event()
        self._task: asyncio.Task[None] | None = None

    def tick(self) -> bool:
        """한 번 실행합니다(작업 스레드에서). 앞 실행이 진행 중이면 건너뛰고 False입니다."""
        if not self._running.acquire(blocking=False):
            logger.info("source_ingestion.skipped reason=already_running")
            return False
        try:
            run_once(self._factory, self._settings, self._stop.is_set)
        except IngestionAborted:
            pass
        except Exception:  # 실패는 run_once가 ERROR로 남겼습니다. 다음 주기에 다시 합니다.
            logger.debug("source_ingestion.tick_failed")
        finally:
            self._running.release()
        return True

    async def _loop(self) -> None:
        while not self._stop.is_set():
            await asyncio.to_thread(self.tick)
            with contextlib.suppress(TimeoutError):
                await asyncio.wait_for(self._wake.wait(), timeout=self._settings.interval_seconds)

    def start(self) -> None:
        self._task = asyncio.get_running_loop().create_task(self._loop())

    async def stop(self, timeout: float = SHUTDOWN_WAIT_SECONDS) -> bool:
        """중단 신호를 보내고 기다립니다. 시간 안에 끝나면 True입니다."""
        self._stop.set()
        self._wake.set()
        if self._task is None:
            return True
        try:
            await asyncio.wait_for(asyncio.shield(self._task), timeout=timeout)
            return True
        except TimeoutError:
            logger.warning("source_ingestion.shutdown_timeout seconds=%s", timeout)
            return False
