"""환경 변수 설정 (NFR6.4, NFR3.5, TS-U8-11).

접속 정보와 키 위치는 환경 변수로만 받습니다. 저장소에 기본 비밀값을 두지 않습니다.
"""

from __future__ import annotations

import os
from collections.abc import Mapping
from dataclasses import dataclass
from pathlib import Path

from sqlalchemy.engine import make_url

DB_URL_ENV = "SETTLEMENT_DB_URL"
MIGRATION_DB_URL_ENV = "SETTLEMENT_MIGRATION_DB_URL"
JWT_PUBLIC_KEYS_DIR_ENV = "SETTLEMENT_JWT_PUBLIC_KEYS_DIR"


class ConfigError(Exception):
    """필수 설정이 없거나 형식이 틀렸습니다. 서비스 시작을 멈추는 치명 오류입니다."""


@dataclass(frozen=True)
class Settings:
    db_url: str
    migration_db_url: str
    jwt_public_keys_dir: Path

    def __repr__(self) -> str:  # 비밀번호가 repr로 새지 않게 합니다.
        return (
            f"Settings(db_url={mask_url(self.db_url)!r}, "
            f"migration_db_url={mask_url(self.migration_db_url)!r}, "
            f"jwt_public_keys_dir={str(self.jwt_public_keys_dir)!r})"
        )


def _read(environ: Mapping[str, str], name: str) -> str | None:
    value = environ.get(name)
    if value is None or not value.strip():
        return None
    return value.strip()


def _validate_url(name: str, url: str) -> str:
    try:
        make_url(url)
    except Exception as exc:  # 형식 오류의 종류와 관계없이 설정 오류로 바꿉니다.
        raise ConfigError(f"{name} 형식이 올바르지 않습니다") from exc
    return url


def migration_db_url(environ: Mapping[str, str] | None = None) -> str:
    """Alembic이 쓸 접속 URL. `SETTLEMENT_MIGRATION_DB_URL`이 없으면 앱 URL을 씁니다."""
    env = os.environ if environ is None else environ
    url = _read(env, MIGRATION_DB_URL_ENV) or _read(env, DB_URL_ENV)
    if url is None:
        raise ConfigError(f"{MIGRATION_DB_URL_ENV} 또는 {DB_URL_ENV}를 설정하세요")
    return _validate_url(MIGRATION_DB_URL_ENV, url)


def load_settings(environ: Mapping[str, str] | None = None) -> Settings:
    """앱 실행에 필요한 설정을 읽습니다. 필수 값이 없으면 `ConfigError`입니다."""
    env = os.environ if environ is None else environ
    missing = [name for name in (DB_URL_ENV, JWT_PUBLIC_KEYS_DIR_ENV) if _read(env, name) is None]
    if missing:
        raise ConfigError("필수 환경 변수가 없습니다: " + ", ".join(missing))
    db_url = _validate_url(DB_URL_ENV, _read(env, DB_URL_ENV) or "")
    return Settings(
        db_url=db_url,
        migration_db_url=migration_db_url(env),
        jwt_public_keys_dir=Path(_read(env, JWT_PUBLIC_KEYS_DIR_ENV) or ""),
    )


def mask_url(url: str) -> str:
    """로그·오류 출력용 URL. 비밀번호를 가립니다. 해석할 수 없으면 값을 보이지 않습니다."""
    try:
        return make_url(url).render_as_string(hide_password=True)
    except Exception:  # 해석하지 못한 URL은 비밀값이 섞였을 수 있어 통째로 가립니다.
        return "<해석할 수 없는 URL>"
