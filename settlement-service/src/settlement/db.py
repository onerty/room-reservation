"""DB 기반: 엔진·연결 풀, 세션 시간대 UTC, 요청 단위 세션, UTC 시각 타입, DB 현재 시각, 이름 잠금 행.

근거: reliability-design 1·2·5절, scalability-design 1절, NFR3.3, NFR3.6.
U9~U11도 이 모듈을 그대로 씁니다.
"""

from __future__ import annotations

from collections.abc import Iterator
from datetime import UTC, datetime
from typing import Any

from fastapi import Request
from sqlalchemy import String, create_engine, event, func, select
from sqlalchemy.dialects import mysql
from sqlalchemy.engine import Engine
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column, sessionmaker
from sqlalchemy.types import TypeDecorator

POOL_SIZE = 5
POOL_MAX_OVERFLOW = 5
POOL_RECYCLE_SECONDS = 3600
CONNECT_TIMEOUT_SECONDS = 5


class Base(DeclarativeBase):
    """정산 전용 스키마의 모든 표가 쓰는 선언 기반."""


class UtcDateTime(TypeDecorator[datetime]):
    """시간대가 있는 UTC 시각만 받는 시각 타입.

    DB에는 시간대 없는 UTC 값을 저장하고, 읽을 때 UTC 시간대를 붙입니다.
    시간대 없는 값을 저장하려 하면 바로 오류입니다(NFR3.6).
    """

    impl = mysql.DATETIME
    cache_ok = True

    def __init__(self, fsp: int = 6) -> None:
        super().__init__(fsp=fsp)

    def process_bind_param(self, value: datetime | None, dialect: Any) -> datetime | None:
        if value is None:
            return None
        if not isinstance(value, datetime):
            raise TypeError(f"datetime 값이 필요합니다: {type(value).__name__}")
        if value.tzinfo is None or value.utcoffset() is None:
            raise ValueError("시간대 없는 시각은 저장할 수 없습니다")
        return value.astimezone(UTC).replace(tzinfo=None)

    def process_result_value(self, value: datetime | None, dialect: Any) -> datetime | None:
        if value is None:
            return None
        return value.replace(tzinfo=UTC)


class SettlementLock(Base):
    """이름 붙은 잠금 행. 행 추가는 Alembic 리비전으로만 합니다(scalability-design 1절)."""

    __tablename__ = "settlement_lock"

    name: Mapped[str] = mapped_column(String(64), primary_key=True)


class LockNotFound(RuntimeError):
    """잠금 행이 없습니다. 마이그레이션이 적용되지 않은 스키마입니다."""


def _set_session_utc(dbapi_connection: Any, _connection_record: Any) -> None:
    cursor = dbapi_connection.cursor()
    try:
        cursor.execute("SET time_zone = '+00:00'")
    finally:
        cursor.close()


def create_db_engine(url: str) -> Engine:
    """연결마다 세션 시간대를 UTC로 고정한 엔진을 만듭니다. 연결은 처음 쓸 때 맺습니다."""
    engine = create_engine(
        url,
        pool_size=POOL_SIZE,
        max_overflow=POOL_MAX_OVERFLOW,
        pool_pre_ping=True,
        pool_recycle=POOL_RECYCLE_SECONDS,
        pool_timeout=CONNECT_TIMEOUT_SECONDS,
        connect_args={"connect_timeout": CONNECT_TIMEOUT_SECONDS},
    )
    event.listen(engine, "connect", _set_session_utc)
    return engine


def create_session_factory(engine: Engine) -> sessionmaker[Session]:
    # 커밋 뒤에도 응답을 만들 수 있게 속성을 만료시키지 않습니다.
    return sessionmaker(bind=engine, expire_on_commit=False)


def get_session(request: Request) -> Iterator[Session]:
    """요청 단위 세션. 정상 종료면 커밋, 예외면 롤백하고 닫습니다(NFR3.3).

    경로에서는 `Depends(get_session, scope="function")`로 써서 응답을 보내기 전에 커밋합니다.
    """
    factory: sessionmaker[Session] = request.app.state.session_factory
    session = factory()
    try:
        yield session
        session.commit()
    except BaseException:
        session.rollback()
        raise
    finally:
        session.close()


def db_utc_now(session: Session) -> datetime:
    """DB 서버의 현재 UTC 시각(마이크로초). 여러 프로세스가 같은 기준 시계를 씁니다."""
    value = session.execute(select(func.utc_timestamp(6))).scalar_one()
    if not isinstance(value, datetime):
        raise RuntimeError("DB 현재 시각을 읽지 못했습니다")
    return value.replace(tzinfo=UTC)


def acquire_lock(session: Session, name: str) -> None:
    """이름 잠금 행을 배타 잠금으로 읽습니다. 트랜잭션이 끝날 때 풀립니다."""
    found = session.execute(
        select(SettlementLock.name).where(SettlementLock.name == name).with_for_update()
    ).scalar_one_or_none()
    if found is None:
        raise LockNotFound(f"잠금 행이 없습니다: {name}")
