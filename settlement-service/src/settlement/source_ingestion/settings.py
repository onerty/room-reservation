"""수집 설정 (infrastructure-specification 환경 변수, NFR6.23).

값은 환경 변수로만 받고, 형식이 틀리면 `ConfigError`로 시작을 멈춥니다.
"""

from __future__ import annotations

import os
import re
from collections.abc import Mapping
from dataclasses import dataclass
from datetime import datetime

from settlement.config import ConfigError

SOURCE_SCHEMA_ENV = "SETTLEMENT_SOURCE_SCHEMA"
ENABLED_ENV = "SETTLEMENT_INGESTION_ENABLED"
INTERVAL_ENV = "SETTLEMENT_INGESTION_INTERVAL_SECONDS"
GAP_WAIT_ENV = "SETTLEMENT_GAP_WAIT_SECONDS"
BATCH_SIZE_ENV = "SETTLEMENT_INGESTION_BATCH_SIZE"
OPERATION_STARTED_AT_ENV = "SETTLEMENT_OPERATION_STARTED_AT"

DEFAULT_INTERVAL_SECONDS = 60
DEFAULT_GAP_WAIT_SECONDS = 600
DEFAULT_BATCH_SIZE = 500

SCHEMA_NAME = re.compile(r"^[A-Za-z0-9_-]{1,64}$")


@dataclass(frozen=True)
class IngestionSettings:
    source_schema: str
    enabled: bool = False
    interval_seconds: int = DEFAULT_INTERVAL_SECONDS
    gap_wait_seconds: int = DEFAULT_GAP_WAIT_SECONDS
    batch_size: int = DEFAULT_BATCH_SIZE
    operation_started_at: datetime | None = None

    def __post_init__(self) -> None:
        validate_schema_name(self.source_schema)


def validate_schema_name(name: str) -> str:
    """기존 스키마 이름은 식별자 규칙만 받습니다(SQL에 백틱으로 감싸 넣기 전 검증)."""
    if not isinstance(name, str) or not SCHEMA_NAME.fullmatch(name):
        raise ConfigError(f"{SOURCE_SCHEMA_ENV}는 영문·숫자·_·- 1~64자여야 합니다")
    return name


def _read(env: Mapping[str, str], name: str) -> str | None:
    value = env.get(name)
    if value is None or not value.strip():
        return None
    return value.strip()


def _int(env: Mapping[str, str], name: str, default: int, low: int, high: int) -> int:
    raw = _read(env, name)
    if raw is None:
        return default
    if not raw.isdigit():
        raise ConfigError(f"{name}는 {low}~{high} 정수여야 합니다")
    value = int(raw)
    if not low <= value <= high:
        raise ConfigError(f"{name}는 {low}~{high} 정수여야 합니다")
    return value


def _bool(env: Mapping[str, str], name: str) -> bool:
    raw = _read(env, name)
    if raw is None:
        return False
    lowered = raw.lower()
    if lowered in ("true", "1", "yes"):
        return True
    if lowered in ("false", "0", "no"):
        return False
    raise ConfigError(f"{name}는 true 또는 false여야 합니다")


def _instant(env: Mapping[str, str], name: str) -> datetime | None:
    raw = _read(env, name)
    if raw is None:
        return None
    try:
        value = datetime.fromisoformat(raw.replace("Z", "+00:00"))
    except ValueError as error:
        raise ConfigError(f"{name}는 시간대가 있는 ISO 8601 시각이어야 합니다") from error
    if value.tzinfo is None or value.utcoffset() is None:
        raise ConfigError(f"{name}는 시간대가 있는 ISO 8601 시각이어야 합니다")
    return value


def load_ingestion_settings(environ: Mapping[str, str] | None = None) -> IngestionSettings | None:
    """기존 스키마 이름이 없으면 수집·대사를 쓰지 않는 것으로 보고 None을 돌려줍니다.

    수집을 켰는데 이름이 없으면 설정 오류입니다.
    """
    env = os.environ if environ is None else environ
    schema = _read(env, SOURCE_SCHEMA_ENV)
    enabled = _bool(env, ENABLED_ENV)
    if schema is None:
        if enabled:
            raise ConfigError(f"{ENABLED_ENV}=true이면 {SOURCE_SCHEMA_ENV}가 필요합니다")
        return None
    return IngestionSettings(
        source_schema=validate_schema_name(schema),
        enabled=enabled,
        interval_seconds=_int(env, INTERVAL_ENV, DEFAULT_INTERVAL_SECONDS, 10, 3600),
        gap_wait_seconds=_int(env, GAP_WAIT_ENV, DEFAULT_GAP_WAIT_SECONDS, 1, 86400),
        batch_size=_int(env, BATCH_SIZE_ENV, DEFAULT_BATCH_SIZE, 1, 5000),
        operation_started_at=_instant(env, OPERATION_STARTED_AT_ENV),
    )
