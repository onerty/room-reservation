"""U9 단위 시험: 수집 설정, 기존 스키마 질의, 사건 본문 검증 (NFR6.22, NFR6.23, NFR7.32, NFR8.9, BR2)."""

from __future__ import annotations

import json
from datetime import UTC, datetime

import pytest

from settlement.config import ConfigError
from settlement.source_ingestion import events
from settlement.source_ingestion.settings import load_ingestion_settings, validate_schema_name
from settlement.source_ingestion.source import STATEMENTS, is_read_only, render

# ---------- 설정 ----------


def test_no_schema_means_ingestion_off() -> None:
    assert load_ingestion_settings({}) is None


def test_enabled_without_schema_is_error() -> None:
    with pytest.raises(ConfigError):
        load_ingestion_settings({"SETTLEMENT_INGESTION_ENABLED": "true"})


def test_settings_defaults_and_values() -> None:
    settings = load_ingestion_settings({"SETTLEMENT_SOURCE_SCHEMA": "yeogi-v2"})
    assert settings is not None
    assert (
        settings.enabled,
        settings.interval_seconds,
        settings.gap_wait_seconds,
        settings.batch_size,
    ) == (
        False,
        60,
        600,
        500,
    )
    custom = load_ingestion_settings(
        {
            "SETTLEMENT_SOURCE_SCHEMA": "src_1",
            "SETTLEMENT_INGESTION_ENABLED": "TRUE",
            "SETTLEMENT_INGESTION_INTERVAL_SECONDS": "10",
            "SETTLEMENT_GAP_WAIT_SECONDS": "1",
            "SETTLEMENT_INGESTION_BATCH_SIZE": "5000",
            "SETTLEMENT_OPERATION_STARTED_AT": "2026-12-01T00:00:00+09:00",
        }
    )
    assert custom is not None
    assert custom.enabled
    assert custom.operation_started_at == datetime(2026, 11, 30, 15, tzinfo=UTC)


@pytest.mark.parametrize(
    ("name", "value"),
    [
        ("SETTLEMENT_INGESTION_INTERVAL_SECONDS", "9"),
        ("SETTLEMENT_INGESTION_INTERVAL_SECONDS", "3601"),
        ("SETTLEMENT_GAP_WAIT_SECONDS", "0"),
        ("SETTLEMENT_INGESTION_BATCH_SIZE", "5001"),
        ("SETTLEMENT_INGESTION_BATCH_SIZE", "-1"),
        ("SETTLEMENT_INGESTION_ENABLED", "maybe"),
        ("SETTLEMENT_OPERATION_STARTED_AT", "2026-12-01T00:00:00"),
        ("SETTLEMENT_OPERATION_STARTED_AT", "어제"),
    ],
)
def test_invalid_setting_is_error(name: str, value: str) -> None:
    with pytest.raises(ConfigError):
        load_ingestion_settings({"SETTLEMENT_SOURCE_SCHEMA": "src", name: value})


@pytest.mark.parametrize("name", ["", "a`b", "a.b", "a b", "x" * 65, "src;DROP"])
def test_schema_name_is_restricted(name: str) -> None:
    with pytest.raises(ConfigError):
        validate_schema_name(name)


# ---------- 기존 스키마 질의 (NFR6.22) ----------


@pytest.mark.parametrize("name", sorted(STATEMENTS))
def test_every_source_statement_is_lock_free_select(name: str) -> None:
    sql = render(name, "yeogi-v2")
    assert is_read_only(sql)
    assert "`yeogi-v2`." in sql


@pytest.mark.parametrize(
    "sql",
    [
        "UPDATE `s`.`payment` SET amount = 0",
        "DELETE FROM `s`.`payment`",
        "SELECT * FROM `s`.`payment` FOR UPDATE",
        "SELECT * FROM `s`.`payment` for share",
        "SELECT * FROM `s`.`payment` LOCK IN SHARE MODE",
        "INSERT INTO `s`.`payment` SELECT * FROM x",
    ],
)
def test_writes_and_locking_reads_are_not_read_only(sql: str) -> None:
    assert not is_read_only(sql)


# ---------- 사건 본문 (BR2, NFR6.23) ----------


def _completed(**overrides: object) -> str:
    body: dict[str, object] = {
        "reservationId": 1,
        "paymentId": 2,
        "accommodationId": 3,
        "hostId": 4,
        "checkOutDate": "2026-12-10",
        "amount": 100,
        "paidAt": "2026-12-01T00:00:00Z",
    }
    body.update(overrides)
    return json.dumps(body)


def test_valid_payment_completed() -> None:
    parsed = events.validate(events.PAYMENT_COMPLETED, _completed())
    assert isinstance(parsed, events.PaymentCompleted)
    assert parsed.amount == 100


@pytest.mark.parametrize(
    ("overrides", "reason"),
    [
        ({"amount": 2**31}, "INVALID_FIELD"),
        ({"hostId": 2**63}, "INVALID_FIELD"),
        ({"amount": -1}, "INVALID_FIELD"),
        ({"amount": "100"}, "INVALID_FIELD"),
        ({"paidAt": "2026-12-01T00:00:00"}, "INVALID_FIELD"),
        ({"checkOutDate": "12/10/2026"}, "INVALID_FIELD"),
        ({"hostId": None}, "INVALID_FIELD"),
    ],
)
def test_invalid_payment_completed(overrides: dict[str, object], reason: str) -> None:
    parsed = events.validate(events.PAYMENT_COMPLETED, _completed(**overrides))
    assert isinstance(parsed, events.Invalid)
    assert parsed.reason == reason


def test_missing_field_and_detail_has_no_input_value() -> None:
    body = json.loads(_completed(amount=987654321987))
    del body["paidAt"]
    parsed = events.validate(events.PAYMENT_COMPLETED, json.dumps(body))
    assert isinstance(parsed, events.Invalid)
    assert parsed.reason == "MISSING_FIELD"
    assert "paidAt" in parsed.detail
    assert "987654321987" not in parsed.detail


def test_unknown_field_is_ignored_for_forward_compatibility() -> None:
    assert isinstance(
        events.validate(events.PAYMENT_COMPLETED, _completed(extra=1)), events.PaymentCompleted
    )


def test_enum_value_outside_contract_is_invalid() -> None:
    body = json.dumps(
        {"reservationId": 1, "previousStatus": None, "newStatus": "DONE", "cause": "CREATED"}
    )
    parsed = events.validate(events.RESERVATION_STATUS_CHANGED, body)
    assert isinstance(parsed, events.Invalid)
    assert parsed.detail.startswith("newStatus:")


def test_not_json_is_invalid() -> None:
    parsed = events.validate(events.PAYMENT_COMPLETED, "{not json")
    assert isinstance(parsed, events.Invalid)


# ---------- 삭제 경로 없음 (NFR5.1) ----------


def test_u9_code_has_no_delete_path() -> None:
    import re
    from pathlib import Path

    package = Path(__file__).resolve().parents[1] / "src" / "settlement" / "source_ingestion"
    pattern = re.compile(
        r"\bDELETE\b|\.delete\(|session\.delete|TRUNCATE|DROP\s+TABLE", re.IGNORECASE
    )
    hits = [
        f"{path.name}:{number}"
        for path in sorted(package.glob("*.py"))
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1)
        if pattern.search(line) and "SourceWriteBlocked" not in line
    ]
    assert hits == []
    from settlement.source_ingestion.api import router

    assert all("DELETE" not in route.methods for route in router.routes)  # type: ignore[attr-defined]
