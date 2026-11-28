"""정산서 작업 잠금 (NFR3.10, scalability-design 1·4절).

작업 전용 연결에서 `settlement_lock` 행 `statement_jobs`를 잡고, 작업이 끝날 때까지 그 트랜잭션을 열어 둡니다.
작업 본문은 다른 세션으로 정산서마다 커밋하므로 묶음 커밋이 작업 잠금을 풀지 않습니다.
"""

from __future__ import annotations

import contextlib
from collections.abc import Iterator

from sqlalchemy import text
from sqlalchemy.engine import Connection, Engine
from sqlalchemy.exc import OperationalError, SQLAlchemyError

from settlement.statement.models import STATEMENT_JOBS_LOCK

LOCK_WAIT_SECONDS = 5
MYSQL_LOCK_WAIT_TIMEOUT = 1205


class JobsBusy(Exception):
    """다른 실행이 작업 잠금을 쥐고 있습니다."""


class LockLost(Exception):
    """작업 잠금 연결이 끊겼습니다. 겹친 실행을 막으려고 작업을 멈춥니다."""


class JobLock:
    def __init__(self, connection: Connection) -> None:
        self._connection = connection

    def ensure(self) -> None:
        """다음 묶음 전에 잠금 연결이 살아 있는지 확인합니다."""
        try:
            self._connection.execute(text("SELECT 1"))
        except SQLAlchemyError as error:
            raise LockLost() from error


def _code(error: OperationalError) -> int | None:
    args = getattr(error.orig, "args", ())
    return args[0] if args and isinstance(args[0], int) else None


@contextlib.contextmanager
def statement_job_lock(engine: Engine) -> Iterator[JobLock]:
    connection = engine.connect()
    try:
        connection.begin()
        connection.execute(text(f"SET SESSION innodb_lock_wait_timeout = {LOCK_WAIT_SECONDS}"))
        try:
            found = connection.execute(
                text("SELECT name FROM settlement_lock WHERE name = :name FOR UPDATE"),
                {"name": STATEMENT_JOBS_LOCK},
            ).first()
        except OperationalError as error:
            if _code(error) == MYSQL_LOCK_WAIT_TIMEOUT:
                raise JobsBusy() from None
            raise
        finally:
            try:
                connection.execute(text("SET SESSION innodb_lock_wait_timeout = DEFAULT"))
            except SQLAlchemyError:
                connection.invalidate()
                raise
        if found is None:
            raise RuntimeError(f"잠금 행이 없습니다: {STATEMENT_JOBS_LOCK}")
        yield JobLock(connection)
    finally:
        with contextlib.suppress(SQLAlchemyError):
            connection.rollback()
        connection.close()
