"""상태 확인과 시작 시 확인 (NFR3.5, NFR3.8, reliability-design 4절). 실제 MySQL이 필요합니다."""

from __future__ import annotations

from pathlib import Path
from typing import Any

import pytest
from fastapi.testclient import TestClient
from sqlalchemy.engine import Engine

from conftest import UNREACHABLE_DB_URL
from settlement import startup
from settlement.config import DB_URL_ENV, JWT_PUBLIC_KEYS_DIR_ENV
from settlement.db import create_db_engine
from settlement.startup import (
    StartupError,
    build_app,
    create_app,
    current_revision,
    head_revision,
    run_startup_checks,
)

pytestmark = pytest.mark.db


@pytest.fixture
def environ(settlement_db_url: str, public_key_dir: Path) -> dict[str, str]:
    return {DB_URL_ENV: settlement_db_url, JWT_PUBLIC_KEYS_DIR_ENV: str(public_key_dir)}


def test_health_is_200_when_database_is_reachable(db_engine: Engine, token_verifier: Any) -> None:
    response = TestClient(build_app(engine=db_engine, token_verifier=token_verifier)).get("/health")
    assert response.status_code == 200
    assert response.json() == {"status": "ok"}


def test_health_is_503_with_wrong_database_url(token_verifier: Any) -> None:
    engine = create_db_engine(UNREACHABLE_DB_URL)
    try:
        response = TestClient(build_app(engine=engine, token_verifier=token_verifier)).get(
            "/health"
        )
    finally:
        engine.dispose()
    assert response.status_code == 503
    assert response.json() == {"status": "unavailable"}


def test_startup_checks_pass_on_migrated_schema(environ: dict[str, str]) -> None:
    result = run_startup_checks(environ)
    try:
        assert current_revision(result.engine) == head_revision()
        assert result.token_verifier.key_ids
    finally:
        result.engine.dispose()


def test_app_starts_and_serves_after_checks(environ: dict[str, str]) -> None:
    with TestClient(create_app(environ)) as client:
        assert client.get("/health").status_code == 200


def test_startup_fails_when_setting_is_missing(environ: dict[str, str]) -> None:
    del environ[JWT_PUBLIC_KEYS_DIR_ENV]
    with pytest.raises(StartupError) as info:
        run_startup_checks(environ)
    assert info.value.step == "config"
    assert JWT_PUBLIC_KEYS_DIR_ENV in info.value.cause


def test_startup_fails_without_public_keys(environ: dict[str, str], tmp_path: Path) -> None:
    environ[JWT_PUBLIC_KEYS_DIR_ENV] = str(tmp_path)
    with pytest.raises(StartupError) as info:
        run_startup_checks(environ)
    assert info.value.step == "keys"


def test_startup_fails_when_database_unreachable_and_hides_password(
    environ: dict[str, str],
) -> None:
    environ[DB_URL_ENV] = UNREACHABLE_DB_URL
    with pytest.raises(StartupError) as info:
        run_startup_checks(environ)
    assert info.value.step == "database"
    assert "nopass" not in str(info.value)


def test_startup_fails_when_schema_revision_is_behind_head(
    environ: dict[str, str], monkeypatch: pytest.MonkeyPatch
) -> None:
    # 코드에 DB보다 새 리비전이 있는 상황(= DB에 마이그레이션 미적용)을 head만 바꿔 만듭니다.
    # 공유 격리 스키마의 alembic_version은 건드리지 않습니다.
    monkeypatch.setattr(startup, "head_revision", lambda: "9999_not_applied")
    with pytest.raises(StartupError) as info:
        run_startup_checks(environ)
    assert info.value.step == "schema_revision"
    assert "alembic upgrade head" in info.value.cause


def test_app_does_not_start_when_checks_fail(
    environ: dict[str, str], monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr(startup, "head_revision", lambda: "9999_not_applied")
    with pytest.raises(StartupError), TestClient(create_app(environ)):
        pass
