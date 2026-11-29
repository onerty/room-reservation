"""앱 생성과 시작 시 확인 (reliability-design 4절, NFR3.5).

요청을 받기 전에 다음을 차례로 확인하고, 하나라도 실패하면 원인을 출력하고 시작을 멈춥니다.
1. 필수 환경 변수  2. 공개 키 적재  3. DB 연결(`SELECT 1`)  4. DB의 Alembic 리비전이 head와 같음
마이그레이션은 자동으로 적용하지 않습니다. `alembic upgrade head`를 먼저 실행합니다.
"""

from __future__ import annotations

import logging
from collections.abc import AsyncIterator, Mapping
from contextlib import asynccontextmanager
from dataclasses import dataclass
from pathlib import Path

from alembic.config import Config
from alembic.migration import MigrationContext
from alembic.script import ScriptDirectory
from fastapi import FastAPI
from sqlalchemy import text
from sqlalchemy.engine import Engine
from sqlalchemy.exc import SQLAlchemyError

from settlement import health
from settlement.auth import KeyLoadError, TokenVerifier, load_public_keys
from settlement.commission_policy import api as commission_rates_api
from settlement.config import ConfigError, load_settings, mask_url
from settlement.db import create_db_engine, create_session_factory
from settlement.dispute import api as dispute_api
from settlement.errors import install_error_handlers
from settlement.request_context import RequestContextMiddleware, clean, configure_logging
from settlement.source_ingestion import api as source_ingestion_api
from settlement.source_ingestion.scheduler import IngestionScheduler
from settlement.source_ingestion.settings import IngestionSettings, load_ingestion_settings
from settlement.source_ingestion.source import install_source_guard
from settlement.statement import api as statement_api
from settlement.statement.aggregate import statement_session_factory
from settlement.statement.jobs import StatementScheduler
from settlement.statement.settings import StatementSettings, load_statement_settings

logger = logging.getLogger("settlement.startup")

MIGRATIONS_DIR = Path(__file__).resolve().parents[2] / "migrations"


class StartupError(Exception):
    """시작 시 확인 실패. `step`은 실패한 확인 단계입니다."""

    def __init__(self, step: str, cause: str) -> None:
        super().__init__(f"{step}: {cause}")
        self.step = step
        self.cause = cause


@dataclass(frozen=True)
class StartupResult:
    engine: Engine
    token_verifier: TokenVerifier
    ingestion_settings: IngestionSettings | None = None
    statement_settings: StatementSettings | None = None


def head_revision() -> str | None:
    config = Config()
    config.set_main_option("script_location", str(MIGRATIONS_DIR))
    return ScriptDirectory.from_config(config).get_current_head()


def current_revision(engine: Engine) -> str | None:
    with engine.connect() as connection:
        return MigrationContext.configure(connection).get_current_revision()


def _db_cause(error: SQLAlchemyError) -> str:
    original = getattr(error, "orig", None) or error
    return clean(f"{type(original).__name__}: {original}")


def run_startup_checks(environ: Mapping[str, str] | None = None) -> StartupResult:
    try:
        settings = load_settings(environ)
        ingestion = load_ingestion_settings(environ)  # U9: 수집 설정(없으면 수집·대사 기능 꺼짐)
        statements = load_statement_settings(environ)  # U10: 정산서 작업 설정
    except ConfigError as error:
        raise StartupError("config", str(error)) from error
    try:
        verifier = TokenVerifier(load_public_keys(settings.jwt_public_keys_dir))
    except KeyLoadError as error:
        raise StartupError("keys", str(error)) from error
    engine = create_db_engine(settings.db_url)
    try:
        try:
            with engine.connect() as connection:
                connection.execute(text("SELECT 1"))
        except SQLAlchemyError as error:
            raise StartupError(
                "database", f"{mask_url(settings.db_url)} 접속 실패 ({_db_cause(error)})"
            ) from error
        try:
            current = current_revision(engine)
            head = head_revision()
        except SQLAlchemyError as error:
            raise StartupError("schema_revision", _db_cause(error)) from error
        if current != head:
            raise StartupError(
                "schema_revision",
                f"DB 리비전 {current}이 최신 리비전 {head}과 다릅니다. alembic upgrade head를 먼저 실행하세요",
            )
    except StartupError:
        engine.dispose()
        raise
    return StartupResult(
        engine=engine,
        token_verifier=verifier,
        ingestion_settings=ingestion,
        statement_settings=statements,
    )


def build_app(
    *,
    engine: Engine,
    token_verifier: TokenVerifier,
    ingestion_settings: IngestionSettings | None = None,
    statement_settings: StatementSettings | None = None,
) -> FastAPI:
    """확인을 마친 엔진과 검증기로 앱을 만듭니다. 테스트도 이 함수를 씁니다."""
    app = FastAPI(title="Settlement API", version="1.0.0")
    install_state(
        app,
        engine=engine,
        token_verifier=token_verifier,
        ingestion_settings=ingestion_settings,
        statement_settings=statement_settings,
    )
    _configure(app)
    return app


def install_state(
    app: FastAPI,
    *,
    engine: Engine,
    token_verifier: TokenVerifier,
    ingestion_settings: IngestionSettings | None = None,
    statement_settings: StatementSettings | None = None,
) -> None:
    app.state.engine = engine
    app.state.session_factory = create_session_factory(engine)
    app.state.statement_session_factory = statement_session_factory(app.state.session_factory)
    app.state.statement_settings = statement_settings or StatementSettings()
    app.state.token_verifier = token_verifier
    app.state.ingestion_settings = ingestion_settings
    if ingestion_settings is not None:
        install_source_guard(
            engine, ingestion_settings.source_schema
        )  # NFR6.22: 기존 스키마에는 SELECT만


def _configure(app: FastAPI) -> None:
    install_error_handlers(app)
    app.add_middleware(RequestContextMiddleware)
    app.include_router(health.router)
    app.include_router(commission_rates_api.router)
    app.include_router(source_ingestion_api.router)
    app.include_router(statement_api.admin_router)
    app.include_router(statement_api.host_router)
    app.include_router(dispute_api.admin_router)
    app.include_router(dispute_api.host_router)


def create_app(environ: Mapping[str, str] | None = None) -> FastAPI:
    """실행용 앱. 시작할 때(lifespan) 확인을 거치고, 실패하면 원인을 로그로 남기고 멈춥니다."""
    configure_logging()

    @asynccontextmanager
    async def lifespan(app: FastAPI) -> AsyncIterator[None]:
        try:
            result = run_startup_checks(environ)
        except StartupError as error:
            logger.error("startup.failed step=%s cause=%s", error.step, clean(error.cause))
            raise
        install_state(
            app,
            engine=result.engine,
            token_verifier=result.token_verifier,
            ingestion_settings=result.ingestion_settings,
            statement_settings=result.statement_settings,
        )
        logger.info("startup.ready keys=%s", ",".join(sorted(result.token_verifier.key_ids)))
        scheduler = None
        if result.ingestion_settings is not None and result.ingestion_settings.enabled:
            scheduler = IngestionScheduler(app.state.session_factory, result.ingestion_settings)
            scheduler.start()
            logger.info(
                "source_ingestion.started interval=%s", result.ingestion_settings.interval_seconds
            )
        statement_jobs = None
        if result.statement_settings is not None and result.statement_settings.enabled:
            statement_jobs = StatementScheduler(
                result.engine, app.state.statement_session_factory, result.statement_settings
            )
            statement_jobs.start()
            logger.info(
                "statement_jobs.started interval=%s", result.statement_settings.interval_seconds
            )
        try:
            yield
        finally:
            if statement_jobs is not None:
                await statement_jobs.stop()
            if scheduler is not None:
                await scheduler.stop()
            result.engine.dispose()

    app = FastAPI(title="Settlement API", version="1.0.0", lifespan=lifespan)
    _configure(app)
    return app
