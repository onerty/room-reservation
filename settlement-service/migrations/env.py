"""Alembic 실행 환경. 정산 전용 스키마에만 적용합니다(TS-U8-6, ADR-002).

접속 URL은 `SETTLEMENT_MIGRATION_DB_URL`(없으면 `SETTLEMENT_DB_URL`)에서 읽고,
세션 시간대는 앱과 같은 엔진 설정으로 UTC에 고정합니다.
"""

from __future__ import annotations

from logging.config import fileConfig

from alembic import context

import settlement.commission_policy.models  # noqa: F401  표를 메타데이터에 등록합니다.
import settlement.dispute.models  # noqa: F401  U11 표도 등록합니다.
import settlement.source_ingestion.models  # noqa: F401  U9 표도 등록합니다.
import settlement.statement.models  # noqa: F401  U10 표도 등록합니다.
from settlement.config import mask_url, migration_db_url
from settlement.db import Base, create_db_engine

config = context.config
if config.config_file_name is not None:
    fileConfig(config.config_file_name)

target_metadata = Base.metadata


def run_migrations_offline() -> None:
    context.configure(
        url=migration_db_url(),
        target_metadata=target_metadata,
        literal_binds=True,
        dialect_opts={"paramstyle": "named"},
    )
    with context.begin_transaction():
        context.run_migrations()


def run_migrations_online() -> None:
    url = migration_db_url()
    engine = create_db_engine(url)
    try:
        with engine.connect() as connection:
            context.configure(connection=connection, target_metadata=target_metadata)
            with context.begin_transaction():
                context.run_migrations()
    except Exception as exc:
        # 접속 문자열을 출력할 때는 비밀번호를 가립니다(NFR6.4).
        raise RuntimeError(f"마이그레이션 실패 ({mask_url(url)}): {type(exc).__name__}") from exc
    finally:
        engine.dispose()


if context.is_offline_mode():
    run_migrations_offline()
else:
    run_migrations_online()
