"""U9 DB 시험 픽스처.

- 기존 서비스 스키마 대역: 정산 격리 스키마 이름 뒤에 `_src`를 붙인 격리 스키마를 세션마다 만들고 지웁니다.
  수집·대사가 읽는 네 표(아웃박스·결제·환불·예약)만 기존 스키마와 같은 열로 만듭니다.
- 시험마다 대역 스키마의 표를 비웁니다(TRUNCATE로 자동 증가 순번도 1부터). 시험 정리 코드입니다.
- 시험이 아웃박스 행을 직접 넣습니다. Spring 쪽 생산은 끝단 간 단계(`tests/e2e/`)가 확인합니다.
"""

from __future__ import annotations

import json
import uuid
from collections.abc import Callable, Iterator
from dataclasses import replace
from datetime import UTC, datetime
from typing import Any

import pytest
from sqlalchemy import text
from sqlalchemy.engine import Engine, make_url

from settlement.source_ingestion.ingest import RunResult, run_once
from settlement.source_ingestion.settings import IngestionSettings
from settlement.source_ingestion.source import install_source_guard

from ..conftest import insert_version

SOURCE_DDL = (
    """CREATE TABLE `settlement_event` (
      `sequence` bigint NOT NULL AUTO_INCREMENT,
      `event_id` char(36) NOT NULL,
      `event_type` varchar(50) NOT NULL,
      `schema_version` int NOT NULL DEFAULT 1,
      `aggregate_type` varchar(30) NOT NULL,
      `aggregate_id` bigint NOT NULL,
      `occurred_at` datetime(6) NOT NULL,
      `payload` json NOT NULL,
      PRIMARY KEY (`sequence`),
      UNIQUE KEY `uq_settlement_event_event_id` (`event_id`)
    ) ENGINE=InnoDB""",
    """CREATE TABLE `payment` (
      `id` bigint NOT NULL AUTO_INCREMENT,
      `amount` int NOT NULL,
      `paid_at` datetime(6) DEFAULT NULL,
      `status` enum('CANCELED','COMPLETED','FAILED','PENDING') DEFAULT NULL,
      `reservation_id` bigint DEFAULT NULL,
      PRIMARY KEY (`id`)
    ) ENGINE=InnoDB""",
    """CREATE TABLE `payment_cancel` (
      `id` bigint NOT NULL AUTO_INCREMENT,
      `canceled_at` datetime(6) DEFAULT NULL,
      `refund_amount` int NOT NULL,
      `payment_id` bigint DEFAULT NULL,
      PRIMARY KEY (`id`)
    ) ENGINE=InnoDB""",
    """CREATE TABLE `reservation` (
      `id` bigint NOT NULL AUTO_INCREMENT,
      `updated_at` datetime(6) DEFAULT NULL,
      `cancel_type` enum('CUSTOMER_CANCEL','UNPAID_EXPIRED') DEFAULT NULL,
      `check_out` date DEFAULT NULL,
      `status` enum('CANCELED','PENDING','RESERVED') DEFAULT NULL,
      PRIMARY KEY (`id`)
    ) ENGINE=InnoDB""",
)
SOURCE_TABLES = ("settlement_event", "payment", "payment_cancel", "reservation")
RATE_FROM = datetime(2020, 1, 1, tzinfo=UTC)


@pytest.fixture(scope="session")
def source_writer(settlement_db_url: str) -> Iterator[Engine]:
    """시험이 대역 스키마에 쓰는 엔진. 수집 엔진(`db_engine`)에는 읽기 전용 훅이 있어 따로 둡니다."""
    from settlement.db import create_db_engine

    engine = create_db_engine(settlement_db_url)
    yield engine
    engine.dispose()


@pytest.fixture(scope="session")
def source_schema(
    db_engine: Engine, source_writer: Engine, settlement_db_url: str
) -> Iterator[str]:
    base = make_url(settlement_db_url).database or "yeogi_verify_stl"
    name = f"{base}_src"
    with source_writer.begin() as connection:
        connection.execute(text(f"DROP DATABASE IF EXISTS `{name}`"))
        connection.execute(
            text(f"CREATE DATABASE `{name}` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci")
        )
        for ddl in SOURCE_DDL:
            connection.execute(text(ddl.replace("CREATE TABLE `", f"CREATE TABLE `{name}`.`", 1)))
    install_source_guard(db_engine, name)
    yield name
    with source_writer.begin() as connection:
        connection.execute(text(f"DROP DATABASE IF EXISTS `{name}`"))


@pytest.fixture(autouse=True)
def clean_source(source_schema: str, source_writer: Engine) -> Iterator[None]:
    yield
    with source_writer.begin() as connection:
        for table in SOURCE_TABLES:
            connection.execute(text(f"TRUNCATE TABLE `{source_schema}`.`{table}`"))


@pytest.fixture
def settings(source_schema: str) -> IngestionSettings:
    return IngestionSettings(source_schema=source_schema, gap_wait_seconds=600, batch_size=500)


@pytest.fixture
def rate(session_factory: Any) -> Any:
    """2020-01-01부터 10.00%인 수수료율 버전(결제 시각보다 이름)."""
    with session_factory() as session:
        return insert_version(
            session, basis_points=1000, effective_from=RATE_FROM, created_at=RATE_FROM
        )


Insert = Callable[..., dict[str, Any]]


@pytest.fixture
def outbox(source_writer: Engine, source_schema: str) -> Insert:
    """아웃박스 행 하나를 커밋합니다. `sequence`를 주면 그 순번으로 넣어 빈틈을 만듭니다."""

    def _insert(
        event_type: str,
        payload: dict[str, Any] | str,
        *,
        sequence: int | None = None,
        event_id: str | None = None,
        aggregate_type: str = "RESERVATION",
        aggregate_id: int | None = None,
        occurred_at: datetime | None = None,
        schema_version: int = 1,
    ) -> dict[str, Any]:
        event_id = event_id or str(uuid.uuid4())
        body = payload if isinstance(payload, str) else json.dumps(payload)
        if aggregate_id is None:
            aggregate_id = payload.get("reservationId", 1) if isinstance(payload, dict) else 1
            if not isinstance(aggregate_id, int) or aggregate_id < 1:
                aggregate_id = 1
        occurred = (occurred_at or datetime.now(UTC)).astimezone(UTC).replace(tzinfo=None)
        columns = "event_id, event_type, schema_version, aggregate_type, aggregate_id, occurred_at, payload"
        values = ":event_id, :event_type, :schema_version, :aggregate_type, :aggregate_id, :occurred_at, :payload"
        params: dict[str, Any] = {
            "event_id": event_id,
            "event_type": event_type,
            "schema_version": schema_version,
            "aggregate_type": aggregate_type,
            "aggregate_id": aggregate_id,
            "occurred_at": occurred,
            "payload": body,
        }
        if sequence is not None:
            columns = "sequence, " + columns
            values = ":sequence, " + values
            params["sequence"] = sequence
        with source_writer.begin() as connection:
            connection.execute(
                # 스키마 이름은 시험이 만든 격리 이름, 열 목록은 고정 문자열입니다.
                text(
                    f"INSERT INTO `{source_schema}`.`settlement_event` ({columns}) VALUES ({values})"
                ),  # noqa: S608
                params,
            )
            seq = sequence or connection.execute(text("SELECT LAST_INSERT_ID()")).scalar_one()
        return {"event_id": event_id, "sequence": int(seq)}

    return _insert


Run = Callable[..., RunResult]


@pytest.fixture
def run(session_factory: Any, settings: IngestionSettings) -> Run:
    def _run(**overrides: Any) -> RunResult:
        return run_once(session_factory, replace(settings, **overrides))

    return _run


def payment_completed(
    reservation_id: int = 101, payment_id: int = 501, **overrides: Any
) -> dict[str, Any]:
    body: dict[str, Any] = {
        "reservationId": reservation_id,
        "accommodationId": 11,
        "hostId": 21,
        "checkOutDate": "2026-12-03",
        "paymentId": payment_id,
        "amount": 100000,
        "paidAt": "2026-11-30T03:00:00Z",
    }
    body.update(overrides)
    return body


def payment_refunded(
    reservation_id: int = 101, payment_id: int = 501, refund_id: int = 701, **overrides: Any
) -> dict[str, Any]:
    body: dict[str, Any] = {
        "reservationId": reservation_id,
        "paymentId": payment_id,
        "refundId": refund_id,
        "refundAmount": 100000,
        "canceledAt": "2026-12-01T03:00:00Z",
        "cancelType": "CUSTOMER_CANCEL",
    }
    body.update(overrides)
    return body


def status_changed(
    reservation_id: int = 101,
    previous: str | None = None,
    new: str = "PENDING",
    cause: str = "CREATED",
) -> dict[str, Any]:
    return {
        "reservationId": reservation_id,
        "previousStatus": previous,
        "newStatus": new,
        "cause": cause,
    }


def scalar(engine: Engine, sql: str, **params: Any) -> Any:
    with engine.connect() as connection:
        return connection.execute(text(sql), params).scalar()
