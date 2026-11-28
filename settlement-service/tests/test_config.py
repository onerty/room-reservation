"""설정 읽기 (NFR6.4, NFR3.5)."""

from __future__ import annotations

from pathlib import Path

import pytest

from settlement.config import ConfigError, load_settings, mask_url, migration_db_url

APP_URL = "mysql+pymysql://app:s3cret@127.0.0.1:3306/yeogi_settlement"
MIGRATION_URL = "mysql+pymysql://mig:m1gpass@127.0.0.1:3306/yeogi_settlement"


def test_load_settings_reads_required_values_and_defaults_migration_url() -> None:
    settings = load_settings(
        {"SETTLEMENT_DB_URL": APP_URL, "SETTLEMENT_JWT_PUBLIC_KEYS_DIR": "/keys"}
    )
    assert settings.db_url == APP_URL
    assert settings.migration_db_url == APP_URL
    assert settings.jwt_public_keys_dir == Path("/keys")


def test_load_settings_uses_separate_migration_url() -> None:
    settings = load_settings(
        {
            "SETTLEMENT_DB_URL": APP_URL,
            "SETTLEMENT_MIGRATION_DB_URL": MIGRATION_URL,
            "SETTLEMENT_JWT_PUBLIC_KEYS_DIR": "/keys",
        }
    )
    assert settings.migration_db_url == MIGRATION_URL


@pytest.mark.parametrize(
    ("environ", "missing"),
    [
        ({"SETTLEMENT_JWT_PUBLIC_KEYS_DIR": "/keys"}, "SETTLEMENT_DB_URL"),
        ({"SETTLEMENT_DB_URL": APP_URL}, "SETTLEMENT_JWT_PUBLIC_KEYS_DIR"),
        ({"SETTLEMENT_DB_URL": "  ", "SETTLEMENT_JWT_PUBLIC_KEYS_DIR": "/k"}, "SETTLEMENT_DB_URL"),
    ],
)
def test_load_settings_fails_when_required_value_missing(
    environ: dict[str, str], missing: str
) -> None:
    with pytest.raises(ConfigError, match=missing):
        load_settings(environ)


def test_invalid_url_is_config_error_without_echoing_value() -> None:
    with pytest.raises(ConfigError) as info:
        load_settings(
            {"SETTLEMENT_DB_URL": "not a url s3cret", "SETTLEMENT_JWT_PUBLIC_KEYS_DIR": "/k"}
        )
    assert "s3cret" not in str(info.value)


def test_migration_db_url_requires_some_url() -> None:
    with pytest.raises(ConfigError):
        migration_db_url({})


def test_mask_url_hides_password_and_settings_repr_has_no_password() -> None:
    assert "s3cret" not in mask_url(APP_URL)
    assert "***" in mask_url(APP_URL)
    assert "s3cret" not in mask_url("::: s3cret")
    settings = load_settings(
        {"SETTLEMENT_DB_URL": APP_URL, "SETTLEMENT_JWT_PUBLIC_KEYS_DIR": "/keys"}
    )
    assert "s3cret" not in repr(settings)
