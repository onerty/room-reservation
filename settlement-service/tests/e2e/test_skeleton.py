"""끝단 간 워킹 스켈레톤(U9 cicd-pipeline 2절 5단계, NFR7.35, NFR7.27).

Spring 쪽 생산자(`SettlementE2eProducerTest`)가 실제 트랜잭션으로 커밋한 아웃박스 사건을 수집해, 결제 시각 수수료율이
고정된 원천 거래와 상태 이력을 만드는지 확인합니다. 늦은 커밋과 롤백 순번도 실제 MySQL 자동 증가로 확인합니다.
`scripts/e2e/run-e2e.sh`가 환경 변수를 주고 실행합니다(`-m e2e`). 그 밖에서는 실행하지 않습니다.

U5부터는 실제 결제·취소 API가 만든 사건(R4·R5)으로 정산서 흐름도 다시 확인합니다(U5 BR5.2, reliability-design 4절).
첫 수집 뒤 R4·R5 체크아웃 달의 정산서를 만들고 확정한 다음 `ingest1.done`을 쓰고, 2차 수집이 R5 환불을 원천 환불로
만들면 반영 작업이 확정 정산서에 환불 조정을 붙이는지 봅니다.
"""

from __future__ import annotations

import json
import os
import time
from collections.abc import Iterator
from dataclasses import dataclass, field
from datetime import date
from pathlib import Path
from typing import Any

import pytest
from sqlalchemy import bindparam, text

from settlement.db import create_db_engine, create_session_factory
from settlement.source_ingestion.ingest import RunResult, run_once
from settlement.source_ingestion.settings import IngestionSettings
from settlement.source_ingestion.source import install_source_guard
from settlement.statement import service
from settlement.statement.aggregate import Actor, statement_session_factory
from settlement.statement.generation import generate_month
from settlement.statement.jobs_lock import statement_job_lock
from settlement.statement.models import SettlementStatement
from settlement.statement.reflection import ReflectionResult, run_reflection
from settlement.statement.settings import StatementSettings

pytestmark = pytest.mark.e2e

PHASE1_WAIT = 180
E2E_ADMIN = Actor("ADMIN", "e2e")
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
    paid: list[tuple[Any, ...]] = field(default_factory=list)
    refunds: list[tuple[Any, ...]] = field(default_factory=list)


@dataclass
class Scenario:
    fixture: dict[str, Any]
    rate_id: int
    runs: list[Snapshot] = field(default_factory=list)
    first_seen_ms: list[int] = field(default_factory=list)
    second: dict[str, Any] = field(default_factory=dict)
    statement_id: int = 0
    confirmed: tuple[Any, ...] = ()
    confirm_seconds: float = 0.0
    reflection: ReflectionResult | None = None
    adjustments: list[tuple[Any, ...]] = field(default_factory=list)
    reflected: tuple[Any, ...] = ()
    expiry_counts: tuple[Any, ...] = ()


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
                    "WHERE reservation_id IN :ids ORDER BY reservation_id"
                ).bindparams(bindparam("ids", expanding=True)),
                {"ids": fixture["reservations"]},
            )
        ]
        paid = [
            tuple(row)
            for row in connection.execute(
                text(
                    "SELECT reservation_id, payment_id, accommodation_id, host_id, check_out_date, amount, origin "
                    "FROM source_transaction WHERE reservation_id IN :ids ORDER BY reservation_id"
                ).bindparams(bindparam("ids", expanding=True)),
                {"ids": fixture["paidReservations"]},
            )
        ]
        refunds = [
            tuple(row)
            for row in connection.execute(
                text(
                    "SELECT refund_id, reservation_id, payment_id, refund_amount, cancel_type FROM source_refund "
                    "WHERE reservation_id IN :ids ORDER BY refund_id"
                ).bindparams(bindparam("ids", expanding=True)),
                {"ids": fixture["paidReservations"]},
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
        paid,
        refunds,
    )


def _confirm_paid_month(
    engine: Any, factory: Any, fixture: dict[str, Any]
) -> tuple[int, tuple[Any, ...]]:
    """R4·R5 체크아웃 달의 정산서를 만들고 확정합니다(U10).

    생성 API의 "끝난 달" 검사는 거치지 않고 작업을 직접 부릅니다.
    """
    statements = statement_session_factory(factory)
    month = date.fromisoformat(fixture["paidCheckOutDate"]).replace(day=1)
    with statement_job_lock(engine) as lock:
        generate_month(statements, lock, month, E2E_ADMIN)
    with statements() as session, session.begin():
        found = (
            session.query(SettlementStatement)
            .filter_by(
                accommodation_id=fixture["accommodationId"],
                host_id=fixture["hostId"],
                target_month=month,
            )
            .one()
        )
        confirmed = service.confirm(
            session,
            found.id,
            expected_version=found.version,
            actor=E2E_ADMIN,
            override_reason=None,
            ingestion=None,
        )
        return confirmed.id, (confirmed.status, confirmed.line_total, confirmed.total_amount)


def _statement_state(
    engine: Any, statement_id: int
) -> tuple[list[tuple[Any, ...]], tuple[Any, ...]]:
    with engine.connect() as connection:
        adjustments = [
            tuple(row)
            for row in connection.execute(
                text(
                    "SELECT adjustment_type, source_type, amount, previous_payout_amount, recalculated_payout_amount "
                    "FROM settlement_adjustment WHERE statement_id = :id ORDER BY id"
                ),
                {"id": statement_id},
            )
        ]
        state = tuple(
            connection.execute(
                text(
                    "SELECT status, adjustment_total, total_amount FROM settlement_statement WHERE id = :id"
                ),
                {"id": statement_id},
            ).one()
        )
    return adjustments, state


def _expiry_counts(engine: Any, reservation_id: int) -> tuple[Any, ...]:
    """U6: 만료 기록, 원천 거래, 정산서 항목, 격리 사건 수."""
    with engine.connect() as connection:
        return tuple(
            connection.execute(
                text(
                    "SELECT (SELECT COUNT(*) FROM unpaid_expiry WHERE reservation_id = :id), "
                    "(SELECT COUNT(*) FROM source_transaction WHERE reservation_id = :id), "
                    "(SELECT COUNT(*) FROM settlement_line_item l JOIN source_transaction t "
                    "ON t.id = l.source_transaction_id WHERE t.reservation_id = :id), "
                    "(SELECT COUNT(*) FROM quarantined_event WHERE reservation_id = :id)"
                ),
                {"id": reservation_id},
            ).one()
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
        # U5: 실제 결제 사건으로 만든 원천 거래로 정산서를 만들고 확정합니다. 생산자의 늦은 커밋 X가 30초 안에
        # ingest1.done을 기다리므로 이 처리 시간도 잽니다.
        confirm_started = time.monotonic()
        found.statement_id, found.confirmed = _confirm_paid_month(engine, factory, fixture)
        found.confirm_seconds = time.monotonic() - confirm_started
        (directory / "ingest1.done").write_text("ok")

        _wait_for(directory, "phase2.ready", SIGNAL_WAIT)
        found.second = json.loads((directory / "fixture2.json").read_text())
        started = time.monotonic()
        found.runs.append(_snapshot(engine, run_once(factory, settings), started, fixture))
        with statement_job_lock(engine) as lock:
            found.reflection = run_reflection(
                statement_session_factory(factory), lock, StatementSettings()
            )
        found.adjustments, found.reflected = _statement_state(engine, found.statement_id)
        time.sleep(GAP_WAIT_SECONDS + 0.5)
        started = time.monotonic()
        found.runs.append(_snapshot(engine, run_once(factory, settings), started, fixture))
        started = time.monotonic()
        found.runs.append(_snapshot(engine, run_once(factory, settings), started, fixture))
        found.expiry_counts = _expiry_counts(engine, fixture["expiredReservation"])
        print(
            f"[e2e] runs={[(s.committed, s.scanned, s.result.applied) for s in found.runs]} "
            f"gaps={found.runs[-1].gaps} first_seen_ms={found.first_seen_ms} "
            f"confirm_seconds={found.confirm_seconds:.2f} confirmed={found.confirmed} reflected={found.reflected}"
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
    # U5: 마지막 사건은 2단계에서 R5 취소가 남긴 환불 사건입니다.
    assert third.committed == third.scanned == scenario.second["lastSequence"]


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


def test_real_payments_become_source_transactions_and_confirmed_statement(
    scenario: Scenario,
) -> None:
    # U5 BR5.2: 실제 결제 API의 PaymentCompleted가 원천 거래가 되고, 그 달 정산서를 만들고 확정할 수 있습니다.
    fx = scenario.fixture
    first = scenario.runs[0]
    assert [(t[0], t[1]) for t in first.paid] == list(
        zip(fx["paidReservations"], fx["paidPayments"], strict=True)
    )
    assert all(
        (t[2], t[3], str(t[4]), t[5], t[6])
        == (fx["accommodationId"], fx["hostId"], fx["paidCheckOutDate"], fx["amount"], "EVENT")
        for t in first.paid
    )
    assert first.refunds == []
    # 두 건 × 50,000원, 수수료 10% → 지급액 90,000원
    status, line_total, total = scenario.confirmed
    assert (line_total, total) == (90000, 90000)
    assert status != "DRAFT"
    assert scenario.confirm_seconds < 10, (
        "ingest1.done 전 정산서 처리가 생산자 대기(30초)에 비해 너무 깁니다"
    )


def test_real_refund_becomes_source_refund_and_refund_adjustment(scenario: Scenario) -> None:
    # U5 BR5.2: 실제 취소 API의 PaymentRefunded가 원천 환불(refundId = 환불 기록 ID)이 되고,
    # 확정 정산서에 환불 조정이 붙습니다.
    fx = scenario.fixture
    second = scenario.runs[1]
    assert second.refunds == [
        (
            scenario.second["refundId"],
            fx["paidReservations"][1],
            fx["paidPayments"][1],
            fx["amount"],
            "CUSTOMER_CANCEL",
        )
    ]
    assert scenario.reflection is not None and scenario.reflection.refund_adjustments == 1
    # 조정의 이전·재계산 지급액은 그 거래(R5) 기준입니다: 45,000원 → 전액 환불 뒤 0원.
    assert scenario.adjustments == [("REFUND", "REFUND", -45000, 45000, 0)]
    assert scenario.reflected[1:] == (-45000, 45000)
    assert scenario.runs[3].refunds == second.refunds  # 다시 수집해도 환불은 한 건


def test_expiry_becomes_unpaid_expiry_without_source_transaction(scenario: Scenario) -> None:
    # U6 NFR7.66, FR14.4: 실제 예약 API로 만든 R6의 미결제 만료 사건이 만료 기록이 되고,
    # 원천 거래·정산서 항목·격리가 없습니다.
    assert scenario.expiry_counts == (1, 0, 0, 0)
