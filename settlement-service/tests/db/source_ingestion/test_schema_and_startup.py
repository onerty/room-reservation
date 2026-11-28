"""U9 표 제약·초기 행, 기존 스키마 훅, 앱 수명 주기의 주기 수집 (BR2.1, BR4.3, BR5.1, NFR3.9, NFR5.1, NFR6.22, NFR7.29).

실제 MySQL이 필요합니다.
"""

from __future__ import annotations

import time
from pathlib import Path
from typing import Any

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import text
from sqlalchemy.engine import Engine
from sqlalchemy.exc import IntegrityError, OperationalError

from settlement.config import DB_URL_ENV, JWT_PUBLIC_KEYS_DIR_ENV
from settlement.source_ingestion.source import SourceWriteBlocked
from settlement.startup import create_app

from .conftest import payment_completed, scalar

pytestmark = pytest.mark.db

TX = (
    "INSERT INTO source_transaction (payment_id, reservation_id, accommodation_id, host_id, check_out_date, "
    "amount, paid_at, commission_rate_version_id, commission_rate_basis_points, backfilled_refund_amount, "
    "origin, source_event_id, created_at) VALUES (:payment, :reservation, 1, 1, '2026-12-10', :amount, "
    "NOW(6), :rate, 1000, :refund, 'EVENT', UUID(), NOW(6))"
)
QUARANTINE = (
    "INSERT INTO quarantined_event (event_id, sequence, event_type, kind, reason_code, payload, status, created_at) "
    "VALUES (:event, :sequence, 'PAYMENT_COMPLETED', 'MALFORMED', 'INVALID_FIELD', JSON_OBJECT(), :status, NOW(6))"
)


def insert(engine: Engine, sql: str, **params: Any) -> None:
    with engine.begin() as connection:
        connection.execute(text(sql), params)


def test_initial_rows(db_engine: Engine) -> None:
    assert (
        scalar(
            db_engine,
            "SELECT CONCAT(committed_position, ':', scanned_position) FROM ingestion_state",
        )
        == "0:0"
    )
    assert (
        scalar(db_engine, "SELECT COUNT(*) FROM settlement_lock WHERE name = 'source_ingestion'")
        == 1
    )


def test_source_transaction_constraints(db_engine: Engine, rate: Any) -> None:
    insert(db_engine, TX, payment=1, reservation=1, amount=100, rate=rate.id, refund=0)
    with pytest.raises(IntegrityError):  # 같은 결제
        insert(db_engine, TX, payment=1, reservation=2, amount=100, rate=rate.id, refund=0)
    with pytest.raises(IntegrityError):  # 같은 예약
        insert(db_engine, TX, payment=2, reservation=1, amount=100, rate=rate.id, refund=0)
    with pytest.raises(OperationalError):  # 음수 금액(검사 제약, MySQL 3819)
        insert(db_engine, TX, payment=3, reservation=3, amount=-1, rate=rate.id, refund=0)
    with pytest.raises(OperationalError):  # 초기 반영 환불 > 금액
        insert(db_engine, TX, payment=4, reservation=4, amount=100, rate=rate.id, refund=101)
    with pytest.raises(IntegrityError):  # 없는 수수료율 버전
        insert(db_engine, TX, payment=5, reservation=5, amount=100, rate=999999, refund=0)


def test_refund_id_is_unique(db_engine: Engine, outbox: Any, run: Any, rate: Any) -> None:
    outbox("PAYMENT_COMPLETED", payment_completed())
    run()
    sql = (
        "INSERT INTO source_refund (refund_id, source_transaction_id, payment_id, reservation_id, refund_amount, "
        "canceled_at, cancel_type, source_event_id, created_at) SELECT 701, id, payment_id, reservation_id, 1, "
        "NOW(6), 'CUSTOMER_CANCEL', UUID(), NOW(6) FROM source_transaction"
    )
    insert(db_engine, sql)
    with pytest.raises(IntegrityError):
        insert(db_engine, sql)


def test_only_one_open_quarantine_row_per_event(db_engine: Engine) -> None:
    event = "11111111-1111-1111-1111-111111111111"
    insert(db_engine, QUARANTINE, event=event, sequence=1, status="RESOLVED")
    insert(db_engine, QUARANTINE, event=event, sequence=1, status="OPEN")
    with pytest.raises(IntegrityError):
        insert(db_engine, QUARANTINE, event=event, sequence=1, status="OPEN")


def test_guard_blocks_write_and_locking_read_on_source_schema(
    db_engine: Engine, source_schema: str
) -> None:
    for sql in (
        f"UPDATE `{source_schema}`.`payment` SET amount = 0",
        f"SELECT * FROM `{source_schema}`.`payment` FOR UPDATE",
        f"DELETE FROM {source_schema}.payment",
    ):
        with pytest.raises(SourceWriteBlocked), db_engine.begin() as connection:
            connection.execute(text(sql))
    with db_engine.connect() as connection:
        assert (
            connection.execute(
                text(f"SELECT COUNT(*) FROM `{source_schema}`.`payment`")
            ).scalar_one()
            == 0
        )


def _environ(
    settlement_db_url: str, public_key_dir: Path, source_schema: str, enabled: str
) -> dict[str, str]:
    return {
        DB_URL_ENV: settlement_db_url,
        JWT_PUBLIC_KEYS_DIR_ENV: str(public_key_dir),
        "SETTLEMENT_SOURCE_SCHEMA": source_schema,
        "SETTLEMENT_INGESTION_ENABLED": enabled,
        "SETTLEMENT_INGESTION_INTERVAL_SECONDS": "10",
    }


def test_app_lifespan_runs_ingestion_only_when_enabled(
    db_engine: Engine,
    settlement_db_url: str,
    public_key_dir: Path,
    source_schema: str,
    outbox: Any,
    rate: Any,
) -> None:
    outbox("PAYMENT_COMPLETED", payment_completed())
    with TestClient(
        create_app(_environ(settlement_db_url, public_key_dir, source_schema, "false"))
    ) as client:
        assert client.get("/health").status_code == 200
        time.sleep(0.5)
    assert scalar(db_engine, "SELECT COUNT(*) FROM source_transaction") == 0

    with TestClient(create_app(_environ(settlement_db_url, public_key_dir, source_schema, "true"))):
        deadline = time.monotonic() + 10
        while (
            time.monotonic() < deadline
            and scalar(db_engine, "SELECT COUNT(*) FROM source_transaction") == 0
        ):
            time.sleep(0.1)
    assert scalar(db_engine, "SELECT COUNT(*) FROM source_transaction") == 1
