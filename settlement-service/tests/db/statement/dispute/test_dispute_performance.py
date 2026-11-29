"""이의 성능 (NFR1.8). 실제 MySQL이 필요합니다.

항목 1,000건 정산서의 이의 제기·승인 한 건과, 이의 1,000건 중 `limit=200` 목록 한 번을 잽니다.
목표는 1초, 실패 상한은 10초입니다(U10 성능 시험과 같은 출력).
"""

from __future__ import annotations

import time
from collections.abc import Iterator

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import select, text

from settlement.startup import build_app
from settlement.statement.models import SettlementStatement

from ..test_performance import load_transactions, report

pytestmark = [pytest.mark.db, pytest.mark.perf]

INSERT_DISPUTES = (
    "INSERT INTO settlement_dispute (statement_id, host_id, content, status, decision_reason, "
    "submitted_at, decided_at, decided_by) "
    "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < :count) "
    "SELECT :statement, :host, CONCAT('이의 ', i), 'REJECTED', '반려', "
    "UTC_TIMESTAMP(6) - INTERVAL i SECOND, UTC_TIMESTAMP(6), 'admin-perf' FROM n"
)


@pytest.fixture
def client(db_engine, token_verifier) -> Iterator[TestClient]:
    with TestClient(build_app(engine=db_engine, token_verifier=token_verifier)) as test_client:
        yield test_client


def test_dispute_response_times(
    db_engine, factory, rate, generate, confirm, statement, client, issue_token
) -> None:
    load_transactions(db_engine, rate.id, 1000, 1, refund_every=0)  # 정산서 1개, 항목 1,000건
    generate()
    confirm(statement(accommodation_id=10000, host_id=20000))
    with factory() as session:
        big = session.scalar(
            select(SettlementStatement.id).where(SettlementStatement.accommodation_id == 10000)
        )
    with db_engine.begin() as connection:
        connection.execute(text(INSERT_DISPUTES), {"count": 999, "statement": big, "host": 20000})
    host = {"Authorization": f"Bearer {issue_token(typ='HOST', sub='h-perf', hostId=20000)}"}
    admin = {"Authorization": f"Bearer {issue_token(sub='admin-perf')}"}

    started = time.monotonic()
    created = client.post(
        f"/api/v1/host/statements/{big}/disputes", json={"content": "누락"}, headers=host
    )
    report("이의 제기(항목 1,000건 정산서)", time.monotonic() - started, 1.0, 10.0, "same")
    assert created.status_code == 201

    started = time.monotonic()
    decided = client.post(
        f"/api/v1/admin/disputes/{created.json()['id']}/decision",
        json={"decision": "APPROVE", "reason": "확인", "adjustmentAmount": 1000},
        headers=admin,
    )
    report("이의 승인(항목 1,000건 정산서)", time.monotonic() - started, 1.0, 10.0, "same")
    assert decided.status_code == 200

    started = time.monotonic()
    listed = client.get("/api/v1/admin/disputes?limit=200", headers=admin)
    report("관리자 이의 목록(1,000건 중 200건)", time.monotonic() - started, 1.0, 10.0, "same")
    assert len(listed.json()) == 200
