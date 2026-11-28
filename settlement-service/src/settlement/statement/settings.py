"""정산서 작업 설정 (infrastructure-specification 2절). 해석은 엄격합니다."""

from __future__ import annotations

import os
from collections.abc import Mapping
from dataclasses import dataclass
from datetime import datetime

from settlement.config import ConfigError

ENABLED_ENV = "SETTLEMENT_STATEMENT_JOBS_ENABLED"
INTERVAL_ENV = "SETTLEMENT_STATEMENT_JOBS_INTERVAL_SECONDS"
OPERATION_STARTED_AT_ENV = "SETTLEMENT_OPERATION_STARTED_AT"
DEFAULT_INTERVAL_SECONDS = 300
MIN_INTERVAL_SECONDS = 60
MAX_INTERVAL_SECONDS = 3600


@dataclass(frozen=True)
class StatementSettings:
    enabled: bool = False
    interval_seconds: int = DEFAULT_INTERVAL_SECONDS
    operation_started_at: datetime | None = None


def _read(env: Mapping[str, str], name: str) -> str | None:
    raw = env.get(name)
    if raw is None or raw.strip() == "":
        return None
    return raw.strip()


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


def _interval(env: Mapping[str, str]) -> int:
    raw = _read(env, INTERVAL_ENV)
    if raw is None:
        return DEFAULT_INTERVAL_SECONDS
    if not raw.isdigit():
        raise ConfigError(
            f"{INTERVAL_ENV}는 {MIN_INTERVAL_SECONDS}~{MAX_INTERVAL_SECONDS} 정수여야 합니다"
        )
    value = int(raw)
    if not MIN_INTERVAL_SECONDS <= value <= MAX_INTERVAL_SECONDS:
        raise ConfigError(
            f"{INTERVAL_ENV}는 {MIN_INTERVAL_SECONDS}~{MAX_INTERVAL_SECONDS} 정수여야 합니다"
        )
    return value


def _instant(env: Mapping[str, str]) -> datetime | None:
    raw = _read(env, OPERATION_STARTED_AT_ENV)
    if raw is None:
        return None
    try:
        value = datetime.fromisoformat(raw.replace("Z", "+00:00"))
    except ValueError as error:
        raise ConfigError(
            f"{OPERATION_STARTED_AT_ENV}는 시간대가 있는 ISO 8601 시각이어야 합니다"
        ) from error
    if value.tzinfo is None or value.utcoffset() is None:
        raise ConfigError(f"{OPERATION_STARTED_AT_ENV}는 시간대가 있는 ISO 8601 시각이어야 합니다")
    return value


def load_statement_settings(environ: Mapping[str, str] | None = None) -> StatementSettings:
    env = os.environ if environ is None else environ
    return StatementSettings(
        enabled=_bool(env, ENABLED_ENV),
        interval_seconds=_interval(env),
        operation_started_at=_instant(env),
    )
