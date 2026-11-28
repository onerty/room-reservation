"""끝단 간 워킹 스켈레톤(U9 cicd-pipeline 2절 5단계, NFR7.35, NFR7.27).

Spring 쪽 생산자(`SettlementE2eProducerTest`)가 실제 트랜잭션으로 커밋한 아웃박스 사건을 수집해, 결제 시각 수수료율이
고정된 원천 거래와 상태 이력을 만드는지 확인합니다. 늦은 커밋과 롤백 순번도 실제 MySQL 자동 증가로 확인합니다.
`scripts/e2e/run-e2e.sh`가 환경 변수를 주고 실행합니다(`-m e2e`). 그 밖에서는 실행하지 않습니다.
"""

from __future__ import annotations

import json
import os
import time
from collections.abc import Iterator
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

import pytest
from sqlalchemy import bindparam, text

from settlement.db import create_db_engine, create_session_factory
from settlement.source_ingestion.ingest import RunResult, run_once
from settlement.source_ingestion.settings import IngestionSettings
from settlement.source_ingestion.source import install_source_guard

pytestmark = pytest.mark.e2e

PHASE1_WAIT = 180
SIGNAL_WAIT = 30
GAP_WAIT_SECONDS = 2


def _env(name: str) -> str:
    value = os.environ.get(name, "").strip()
    if not value:
        pytest.fail(f"{name}가 없습니다. scripts/e2e/run-e2e.sh로 실행하세요", pytrace=False)
    return value


def _producer_alive(directory: Path) -> bool:
    pid_file = directory / "producer.pid"
    if not pid_file.exists():
        return True
    try:
        os.killpg(int(pid_file.read_text().strip()), 0)
    except ProcessLookupError:
        return False
    except PermissionError:
        return True
    return True


def _wait_for(directory: Path, name: str, seconds: int) -> None:
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if (directory / name).exists():
            return
        if not _producer_alive(directory):
            pytest.fail(f"Spring 생산자가 {name} 전에 끝났습니다", pytrace=False)
        time.sleep(0.5)
    pytest.fail(f"{name}을 {seconds}초 안에 받지 못했습니다", pytrace=False)


@dataclass
class Snapshot:
    result: RunResult
    elapsed_after_run: float
    committed: int
    scanned: int
    gaps: dict[int, str]
    transactions: list[tuple[Any, ...]]
    history: int
    processed: int


@dataclass
class Scenario:
    fixture: dict[str, Any]
    rate_id: int
    runs: list[Snapshot] = field(default_factory=list)
    first_seen_ms: list[int] = field(default_factory=list)


def _snapshot(engine: Any, result: RunResult, started: float, fixture: dict[str, Any]) -> Snapshot:
    with engine.connect() as connection:
        committed, scanned = connection.execute(
            text("SELECT committed_position, scanned_position FROM ingestion_state WHERE id = 1")
        ).one()
        gaps = dict(connection.execute(text("SELECT sequence, status FROM outbox_gap")).all())
        transactions = [
            tuple(row)
            for row in connection.execute(
                text(
                    "SELECT reservation_id, payment_id, accommodation_id, host_id, check_out_date, amount, "
                    "commission_rate_version_id, commission_rate_basis_points, origin FROM source_transaction "
                    "ORDER BY reservation_id"
                )
            )
        ]
        history = connection.execute(
            text(
                "SELECT COUNT(*) FROM reservation_status_history WHERE reservation_id IN :ids"
            ).bindparams(bindparam("ids", expanding=True)),
            {"ids": fixture["reservations"]},
        ).scalar_one()
        processed = connection.execute(text("SELECT COUNT(*) FROM processed_event")).scalar_one()
    return Snapshot(
        result,
        time.monotonic() - started,
        int(committed),
        int(scanned),
        {int(k): v for k, v in gaps.items()},
        transactions,
        int(history),
        int(processed),
    )


@pytest.fixture(scope="module")
def scenario() -> Iterator[Scenario]:
    directory = Path(_env("SETTLEMENT_E2E_DIR"))
    engine = create_db_engine(_env("SETTLEMENT_DB_URL"))
    settings = IngestionSettings(
        source_schema=_env("SETTLEMENT_SOURCE_SCHEMA"), gap_wait_seconds=GAP_WAIT_SECONDS
    )
    install_source_guard(engine, settings.source_schema)
    factory = create_session_factory(engine)
    try:
        _wait_for(directory, "phase1.ready", PHASE1_WAIT)
        fixture = json.loads((directory / "fixture.json").read_text())
        with engine.begin() as connection:
            connection.execute(
                text(
                    "INSERT INTO commission_rate_version (rate_basis_points, effective_from, created_by, created_at) "
                    "VALUES (1000, '2020-01-01 00:00:00', 'e2e', UTC_TIMESTAMP(6))"
                )
            )
            rate_id = int(connection.execute(text("SELECT LAST_INSERT_ID()")).scalar_one())
        found = Scenario(fixture=fixture, rate_id=rate_id)

        started = time.monotonic()
        found.runs.append(_snapshot(engine, run_once(factory, settings), started, fixture))
        with engine.connect() as connection:
            delays = (
                connection.execute(
                    text(
                        "SELECT TIMESTAMPDIFF(MICROSECOND, e.occurred_at, p.processed_at) FROM processed_event p "
                        f"JOIN `{settings.source_schema}`.`settlement_event` e ON e.event_id = p.event_id"  # noqa: S608
                    )
                )
                .scalars()
                .all()
            )
        found.first_seen_ms = sorted(int(value) // 1000 for value in delays)
        (directory / "ingest1.done").write_text("ok")

        _wait_for(directory, "phase2.ready", SIGNAL_WAIT)
        started = time.monotonic()
        found.runs.append(_snapshot(engine, run_once(factory, settings), started, fixture))
        time.sleep(GAP_WAIT_SECONDS + 0.5)
        started = time.monotonic()
        found.runs.append(_snapshot(engine, run_once(factory, settings), started, fixture))
        started = time.monotonic()
        found.runs.append(_snapshot(engine, run_once(factory, settings), started, fixture))
        print(
            f"[e2e] runs={[(s.committed, s.scanned, s.result.applied) for s in found.runs]} "
            f"gaps={found.runs[-1].gaps} first_seen_ms={found.first_seen_ms}"
        )
        yield found
    finally:
        engine.dispose()


def test_first_run_creates_source_transaction_with_fixed_rate(scenario: Scenario) -> None:
    fx = scenario.fixture
    first = scenario.runs[0]
    assert first.elapsed_after_run < GAP_WAIT_SECONDS, "1회 수집 단정이 빈틈 대기보다 늦었습니다"
    assert (
        fx["reservations"][0],
        fx["payments"][0],
        fx["accommodationId"],
        fx["hostId"],
    ) == first.transactions[0][:4]
    assert str(first.transactions[0][4]) == fx["checkOutDate"]
    assert first.transactions[0][5:] == (fx["amount"], scenario.rate_id, 1000, "EVENT")


def test_first_run_stores_status_history_from_reservation_api(scenario: Scenario) -> None:
    assert scenario.runs[0].history == 3


def test_late_commit_is_pending_then_resolved(scenario: Scenario) -> None:
    fx = scenario.fixture
    first, second = scenario.runs[0], scenario.runs[1]
    assert first.gaps[fx["lateSequence"]] == "PENDING"
    assert fx["earlySequence"] not in first.gaps
    assert [t[0] for t in first.transactions] == [fx["reservations"][0], fx["reservations"][2]]
    assert first.committed < fx["rolledBackSequence"]
    assert second.gaps[fx["lateSequence"]] == "RESOLVED"
    assert [t[0] for t in second.transactions] == sorted(fx["reservations"])


def test_rolled_back_sequence_stays_a_gap_and_expires(scenario: Scenario) -> None:
    fx = scenario.fixture
    second, third = scenario.runs[1], scenario.runs[2]
    assert second.gaps[fx["rolledBackSequence"]] == "PENDING"
    assert second.committed < fx["rolledBackSequence"]
    assert third.gaps[fx["rolledBackSequence"]] == "EXPIRED"
    assert third.committed == third.scanned == fx["earlySequence"]


def test_rerun_changes_nothing(scenario: Scenario) -> None:
    third, fourth = scenario.runs[2], scenario.runs[3]
    assert fourth.result.applied == 0 and fourth.result.read == 0
    assert (fourth.committed, fourth.scanned, fourth.transactions, fourth.processed) == (
        third.committed,
        third.scanned,
        third.transactions,
        third.processed,
    )


def test_measured_first_seen_delay_is_recorded(scenario: Scenario) -> None:
    # NFR7.27: 사건 기록 시각부터 수집이 처음 본 시각까지(ms). 측정값은 출력하고 code-summary에 남깁니다.
    assert scenario.first_seen_ms
    print(
        f"[e2e] first_seen_delay_ms max={max(scenario.first_seen_ms)} all={scenario.first_seen_ms}"
    )
    assert max(scenario.first_seen_ms) < 60_000, (
        "커밋된 사건은 수집 주기(60초) 안에 처음 보여야 합니다"
    )
