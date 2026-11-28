"""정산서 성능 (NFR1.4~NFR1.7). 실제 MySQL이 필요합니다.

- 생성: 기본은 축소판(호스트 100명, 원천 거래 1만 건, 상한 1분)입니다.
  `SETTLEMENT_PERF_FULL=1`이면 전체 규모(1,000명, 10만 건, 상한 10분)입니다.
  축소판 통과만으로 NFR1.4를 충족했다고 기록하지 않습니다(cicd-pipeline 2절). 전체 규모 결과는 code-summary에 남깁니다.
- 반영 작업(미반영 환불 1,000건)과 조회(항목 1,000건 상세, 정산서 1,000건 목록)는 매 검증에서 같은 규모로 돕니다.
"""

from __future__ import annotations

import os
import time
from collections.abc import Iterator

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import func, select, text

from settlement.startup import build_app
from settlement.statement.models import SettlementLineItem, SettlementStatement

from .conftest import OCT

pytestmark = [pytest.mark.db, pytest.mark.perf]

FULL = os.environ.get("SETTLEMENT_PERF_FULL") == "1"

INSERT_TRANSACTIONS = (
    "INSERT INTO source_transaction (payment_id, reservation_id, accommodation_id, host_id, "
    "check_out_date, amount, paid_at, commission_rate_version_id, commission_rate_basis_points, "
    "backfilled_refund_amount, origin, source_event_id, created_at) "
    "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < :count) "
    "SELECT :base + i, :base + i, :owner + MOD(i, :hosts), :owner + 10000 + MOD(i, :hosts), "
    "DATE('2025-10-01') + INTERVAL MOD(i, 28) DAY, 100000, UTC_TIMESTAMP(6), :rate, 1000, 0, "
    "'EVENT', UUID(), UTC_TIMESTAMP(6) FROM n"
)
INSERT_REFUNDS = (
    "INSERT INTO source_refund (refund_id, source_transaction_id, payment_id, reservation_id, "
    "refund_amount, canceled_at, cancel_type, source_event_id, created_at) "
    "SELECT payment_id + 50000000, id, payment_id, reservation_id, 10000, UTC_TIMESTAMP(6), "
    "'CUSTOMER_CANCEL', UUID(), UTC_TIMESTAMP(6) FROM source_transaction "
    "WHERE payment_id > :base AND payment_id <= :base + :count AND MOD(payment_id, :every) = 0"
)


def report(name: str, elapsed: float, target: float, limit: float, scale: str) -> None:
    verdict = "목표 충족" if elapsed <= target else "목표 초과(상한 안)"
    print(
        f"\n[perf] scale={scale} {name}: {elapsed:.3f}s (목표 {target:.1f}s, 실패 상한 {limit:.1f}s) {verdict}"
    )
    assert elapsed < limit


def load_transactions(
    engine,
    rate_id: int,
    count: int,
    hosts: int,
    *,
    base: int = 1_000_000,
    owner: int = 10000,
    refund_every: int = 10,
) -> None:
    """(숙소 owner+k, 호스트 owner+10000+k) k=0..hosts-1에 거래를 나눠 넣습니다. refund_every번째마다 환불 1건."""
    params = {"count": count, "hosts": hosts, "base": base, "rate": rate_id, "owner": owner}
    with engine.begin() as connection:
        connection.execute(text("SET SESSION cte_max_recursion_depth = 1000000"))
        connection.execute(text(INSERT_TRANSACTIONS), params)
        if refund_every:
            connection.execute(
                text(INSERT_REFUNDS), {"base": base, "count": count, "every": refund_every}
            )


def test_monthly_generation_time(db_engine, factory, rate, generate) -> None:
    count, hosts, limit, scale = (
        (100_000, 1000, 600.0, "full") if FULL else (10_000, 100, 60.0, "reduced")
    )
    load_transactions(db_engine, rate.id, count, hosts)
    started = time.monotonic()
    first = generate(OCT)
    elapsed = time.monotonic() - started
    report(f"월 초안 생성(호스트 {hosts:,}명, 거래 {count:,}건)", elapsed, limit, limit, scale)
    assert (first.created, first.failed) == (hosts, 0)
    with factory() as session:
        versions = dict(
            session.execute(select(SettlementStatement.id, SettlementStatement.version)).all()
        )
        assert session.scalar(select(func.count()).select_from(SettlementLineItem)) == count
    started = time.monotonic()
    again = generate(OCT)
    allowed = elapsed * 1.5 + 1
    report("같은 달 재생성(변화 없음)", time.monotonic() - started, allowed, allowed, scale)
    assert (again.created, again.refreshed) == (0, 0)
    with factory() as session:
        assert (
            dict(session.execute(select(SettlementStatement.id, SettlementStatement.version)).all())
            == versions
        )


def test_reflection_of_1000_refunds(db_engine, rate, generate, statement, confirm, reflect) -> None:
    load_transactions(db_engine, rate.id, 1000, 1, refund_every=0)
    generate(OCT)
    confirm(statement(accommodation_id=10000, host_id=20000))
    with db_engine.begin() as connection:
        connection.execute(text(INSERT_REFUNDS), {"base": 1_000_000, "count": 1000, "every": 1})
    started = time.monotonic()
    result = reflect()
    report("확정 후 반영(미반영 환불 1,000건)", time.monotonic() - started, 60.0, 60.0, "same")
    assert result.refund_adjustments == 1000


@pytest.fixture
def client(db_engine, token_verifier) -> Iterator[TestClient]:
    with TestClient(build_app(engine=db_engine, token_verifier=token_verifier)) as test_client:
        yield test_client


def test_detail_and_list_response_time(
    db_engine, factory, rate, generate, client, issue_token
) -> None:
    load_transactions(db_engine, rate.id, 1000, 1)  # 정산서 1개, 항목 1,000건(환불 100건)
    load_transactions(db_engine, rate.id, 999, 999, base=3_000_000, owner=40000, refund_every=0)
    generate(OCT)
    admin = {"Authorization": f"Bearer {issue_token(sub='admin-perf')}"}
    with factory() as session:
        big = session.scalar(
            select(SettlementStatement.id).where(SettlementStatement.accommodation_id == 10000)
        )
        assert session.scalar(select(func.count()).select_from(SettlementStatement)) == 1000
    client.get(f"/api/v1/admin/statements/{big}", headers=admin)  # 준비 실행
    started = time.monotonic()
    detail = client.get(f"/api/v1/admin/statements/{big}", headers=admin)
    report("관리자 상세(항목 1,000건)", time.monotonic() - started, 1.0, 10.0, "same")
    assert len(detail.json()["lineItems"]) == 1000
    started = time.monotonic()
    pages = [
        client.get(f"/api/v1/admin/statements?limit=200&offset={o}", headers=admin)
        for o in range(0, 1000, 200)
    ]
    report(
        "관리자 목록(정산서 1,000건, 200건씩 5쪽)", time.monotonic() - started, 1.0, 10.0, "same"
    )
    assert sum(len(page.json()) for page in pages) == 1000
