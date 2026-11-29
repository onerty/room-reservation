"""초기 반영 끝단 간(U7 NFR7.88, NFR7.89, B7 완료 조건).

배치 쪽 생산자(`SettlementBackfillE2eProducerTest`)가 실제 작업으로 기록한 초기 반영 사건을 수집하고,
대사와 관리자 지정을 확인합니다. 앞 단계의 거래·빈틈·격리가 같은 스키마에 남아 있으므로,
단정은 예약 ID 기준이거나 실행 전후 차이입니다.
"""

from __future__ import annotations

import json
import os
from collections.abc import Iterator
from dataclasses import dataclass
from datetime import date, datetime
from pathlib import Path
from typing import Any

import pytest
from sqlalchemy import bindparam, text

from settlement.db import create_db_engine, create_session_factory
from settlement.source_ingestion.admin import Attribution, resolve_attribution
from settlement.source_ingestion.ingest import run_once
from settlement.source_ingestion.reconciliation import reconcile
from settlement.source_ingestion.settings import load_ingestion_settings
from settlement.source_ingestion.source import install_source_guard
from settlement.statement.aggregate import Actor, statement_session_factory
from settlement.statement.generation import generate_month
from settlement.statement.jobs_lock import statement_job_lock

pytestmark = pytest.mark.e2e

ADMIN = Actor("ADMIN", "backfill-e2e")
RELEASED = "HELD:PAYMENT_NOT_INGESTED:RESOLVED"


@dataclass
class State:
    transactions: dict[str, tuple[Any, ...]]
    refunds: dict[str, int]
    reviews: dict[str, tuple[str, str]]
    quarantined: dict[str, list[str]]
    backfill: dict[str, int | None]
    needs_review: dict[str, int]
    mismatches: list[Any]
    lines: dict[str, tuple[int, int]]


@dataclass
class Scenario:
    fixture: dict[str, Any]
    before: State
    collected: State
    attributed: State
    recollected: State
    applied_again: int


def _env(name: str) -> str:
    value = os.environ.get(name, "").strip()
    if not value:
        pytest.fail(f"{name}가 없습니다. scripts/e2e/run-e2e.sh로 실행하세요", pytrace=False)
    return value


def _state(engine: Any, factory: Any, settings: Any, reservations: dict[str, Any]) -> State:
    names = {int(entry["id"]): name for name, entry in reservations.items()}

    def rows(connection: Any, sql: str) -> list[Any]:
        query = text(sql).bindparams(bindparam("ids", expanding=True))
        return list(connection.execute(query, {"ids": list(names)}).all())

    with engine.connect() as connection:
        transactions = {
            names[r[0]]: tuple(r[1:])
            for r in rows(
                connection,
                "SELECT reservation_id, origin, payment_id, accommodation_id, host_id, amount, "
                "backfilled_refund_amount FROM source_transaction WHERE reservation_id IN :ids",
            )
        }
        refunds = {
            names[r[0]]: int(r[1])
            for r in rows(
                connection,
                "SELECT reservation_id, SUM(refund_amount) FROM source_refund "
                "WHERE reservation_id IN :ids GROUP BY reservation_id",
            )
        }
        reviews = {
            names[r[0]]: (r[1], r[2])
            for r in rows(
                connection,
                "SELECT reservation_id, status, issues FROM attribution_review "
                "WHERE reservation_id IN :ids",
            )
        }
        quarantined: dict[str, list[str]] = {}
        for r in rows(
            connection,
            "SELECT reservation_id, CONCAT(kind, ':', reason_code, ':', status) "
            "FROM quarantined_event WHERE reservation_id IN :ids ORDER BY id",
        ):
            quarantined.setdefault(names[r[0]], []).append(r[1])
        lines = {
            names[r[0]]: (int(r[1]), int(r[2]))
            for r in rows(
                connection,
                "SELECT t.reservation_id, l.refund_amount_total, l.payout_amount "
                "FROM settlement_line_item l JOIN source_transaction t "
                "ON t.id = l.source_transaction_id WHERE t.reservation_id IN :ids",
            )
        }
    with factory() as session:
        result = reconcile(session, settings)
    return State(
        transactions,
        refunds,
        reviews,
        quarantined,
        result["categories"]["backfill"],
        result["categories"]["needsReview"],
        result["mismatches"],
        lines,
    )


def _resolve(
    engine: Any, factory: Any, settings: Any, entry: dict[str, Any], resolution: str, refund: int
) -> None:
    with engine.connect() as connection:
        review_id = connection.execute(
            text("SELECT id FROM attribution_review WHERE reservation_id = :id"),
            {"id": entry["id"]},
        ).scalar_one()
    attribution = Attribution(
        host_id=entry["hostId"],
        accommodation_id=entry["accommodationId"],
        payment_id=entry["paymentId"],
        paid_amount=entry["amount"],
        paid_at=datetime.fromisoformat(entry["paidAt"]),
        check_out_date=date.fromisoformat(entry["checkOut"]),
        refund_amount=refund,
    )
    with factory() as session, session.begin():
        resolve_attribution(
            session,
            settings,
            review_id=review_id,
            resolution=resolution,
            reason="시스템 밖 기록 확인",
            actor="backfill-e2e",
            attribution=attribution if resolution == "ATTRIBUTE" else None,
        )


def _generate(engine: Any, factory: Any, fixture: dict[str, Any]) -> None:
    with statement_job_lock(engine) as lock:
        generate_month(
            statement_session_factory(factory),
            lock,
            date.fromisoformat(fixture["checkOutMonth"]),
            ADMIN,
        )


@pytest.fixture(scope="module")
def scenario() -> Iterator[Scenario]:
    directory = Path(_env("SETTLEMENT_E2E_DIR"))
    engine = create_db_engine(_env("SETTLEMENT_DB_URL"))
    settings = load_ingestion_settings()
    assert settings is not None and settings.operation_started_at is not None
    install_source_guard(engine, settings.source_schema)
    factory = create_session_factory(engine)
    fixture = json.loads((directory / "backfill.json").read_text())
    reservations = fixture["reservations"]
    assert datetime.fromisoformat(fixture["startedAt"]) == settings.operation_started_at
    try:
        before = _state(engine, factory, settings, reservations)
        run_once(factory, settings)
        _generate(engine, factory, fixture)
        collected = _state(engine, factory, settings, reservations)

        amount = reservations["canceledBeforeU5"]["amount"]
        for name, resolution, refund in (
            ("notCanceled", "ATTRIBUTE", 0),
            ("canceledBeforeU5", "ATTRIBUTE", amount),
            ("canceledAfterBackfill", "ATTRIBUTE", 0),
            ("unlinked", "EXCLUDE", 0),
        ):
            _resolve(engine, factory, settings, reservations[name], resolution, refund)
        _generate(engine, factory, fixture)
        attributed = _state(engine, factory, settings, reservations)

        again = run_once(factory, settings)
        recollected = _state(engine, factory, settings, reservations)
        print(
            f"[backfill-e2e] events={fixture['events']} targets={attributed.backfill} "
            f"needsReview={attributed.needs_review} lines={attributed.lines}"
        )
        yield Scenario(fixture, before, collected, attributed, recollected, again.applied)
    finally:
        engine.dispose()


def test_completed_cases_wait_for_review_and_recorded_cancels_become_transactions(
    scenario: Scenario,
) -> None:
    state = scenario.collected
    reservations = scenario.fixture["reservations"]
    # COMPLETED는 원천 거래도 정산서 항목도 없습니다(Q3 A, NFR7.89).
    # `evented`는 초기 반영이 아니라 결제 완료 사건으로 들어옵니다(Q2 A).
    confirmed = {"canceledBeforeStart", "canceledAfterStart", "evented"}
    assert set(state.transactions) == confirmed
    assert state.transactions["evented"][0] == "EVENT"
    assert set(state.lines) <= confirmed
    for name, refund in (("canceledBeforeStart", "amount"), ("canceledAfterStart", None)):
        entry = reservations[name]
        assert state.transactions[name] == (
            "BACKFILL",
            entry["paymentId"],
            entry["accommodationId"],
            entry["hostId"],
            entry["amount"],
            entry["amount"] if refund else 0,
        )
    # T 이후에 취소된 CANCELED 건은 환불 사건으로 0원이 됩니다.
    assert state.refunds == {"canceledAfterStart": reservations["canceledAfterStart"]["amount"]}
    assert state.reviews == {
        "notCanceled": ("OPEN", "CANCEL_UNCERTAIN"),
        "canceledBeforeU5": ("OPEN", "CANCEL_UNCERTAIN"),
        "canceledAfterBackfill": ("OPEN", "CANCEL_UNCERTAIN"),
        "unconfirmed": ("OPEN", "CANCEL_UNCERTAIN"),
        "unlinked": ("OPEN", "CANCEL_UNCERTAIN,MISSING_HOST_LINK"),
    }
    # 환불 사건이 초기 반영보다 먼저 기록된 CANCELED 건은 보류됐다가 거래가 생기면 풀립니다.
    assert state.quarantined == {
        "canceledAfterStart": [RELEASED],
        "canceledAfterBackfill": ["HELD:PAYMENT_NOT_INGESTED:OPEN"],
    }


def test_reconciliation_matches_the_backfill_events(scenario: Scenario) -> None:
    before, after = scenario.before, scenario.collected
    events = scenario.fixture["events"]
    assert after.backfill["source"] == events["afterRun"]
    assert after.backfill["settlement"] - before.backfill["settlement"] == events["afterRun"]
    # 재실행 뒤에도 사건 수가 같습니다.
    assert events["afterRerun"] == events["afterRun"]
    assert after.needs_review["settlement"] - before.needs_review["settlement"] == 5
    assert after.needs_review["source"] - before.needs_review["source"] == 5
    # 시작 월 전 체크아웃과 결제 완료 사건이 있는 예약은 들어오지 않습니다.
    assert "beforeMonth" not in after.transactions
    assert not {"beforeMonth", "evented"} & set(after.reviews)


def test_admin_attribution_moves_reviews_to_transactions(scenario: Scenario) -> None:
    state, before = scenario.attributed, scenario.collected
    reservations = scenario.fixture["reservations"]
    amount = reservations["notCanceled"]["amount"]
    for name, refund in (
        ("notCanceled", 0),
        ("canceledBeforeU5", amount),
        ("canceledAfterBackfill", 0),
    ):
        assert state.transactions[name][0] == "ADMIN"
        assert state.transactions[name][4:] == (amount, refund)
        assert state.reviews[name][0] == "ATTRIBUTED"
    assert state.reviews["unlinked"][0] == "EXCLUDED"
    assert state.reviews["unconfirmed"][0] == "OPEN"
    assert "unconfirmed" not in state.transactions
    # 보류된 환불은 지정 뒤 반영됩니다.
    assert state.refunds["canceledAfterBackfill"] == amount
    assert state.quarantined == {
        "canceledAfterStart": [RELEASED],
        "canceledAfterBackfill": [RELEASED],
    }
    # 지급액: 취소되지 않은 두 건만 수수료 10%를 뺀 금액이고, 나머지는 0원이거나 항목이 없습니다.
    payouts = {name: line[1] for name, line in state.lines.items()}
    assert payouts["notCanceled"] == payouts["evented"] == amount - amount // 10
    assert sum(p for name, p in payouts.items() if name not in ("notCanceled", "evented")) == 0
    assert not {"unconfirmed", "unlinked"} & set(payouts)
    # 확인 대기는 네 건 줄고 대사 초기 반영 정산 수는 그대로입니다.
    assert before.needs_review["settlement"] - state.needs_review["settlement"] == 4
    assert state.backfill == before.backfill


def test_collecting_again_changes_nothing(scenario: Scenario) -> None:
    assert scenario.applied_again == 0
    first, second = scenario.attributed, scenario.recollected
    assert (second.transactions, second.refunds, second.reviews, second.quarantined) == (
        first.transactions,
        first.refunds,
        first.reviews,
        first.quarantined,
    )
    assert second.backfill == first.backfill
