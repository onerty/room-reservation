"""성능 측정 (NFR1.1, NFR1.2, performance-design 3절). 실제 MySQL이 필요합니다.

실패 조건은 목표의 10배(조회 1,000회 20초, 요청 1건 3초)입니다. 목표(2초, 300ms)는 측정값과 함께 출력하고,
넘더라도 실패로 처리하지 않습니다(공유 러너의 절대 시간 편차). 측정값은 출력 캡처를 끄고 바로 출력합니다.
"""

from __future__ import annotations

import random
import time
from collections.abc import Iterator
from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import insert
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session

from settlement.commission_policy.models import CommissionRateVersion
from settlement.commission_policy.service import effective_rate_at
from settlement.startup import build_app

pytestmark = [pytest.mark.db, pytest.mark.perf]

VERSION_COUNT = 1_000
LOOKUP_COUNT = 1_000
FIRST_EFFECTIVE = datetime(2000, 1, 1, tzinfo=UTC)
LOOKUP_TARGET_SECONDS = 2.0
LOOKUP_LIMIT_SECONDS = 20.0
REQUEST_TARGET_SECONDS = 0.3
REQUEST_LIMIT_SECONDS = 3.0
RATES_PATH = "/api/v1/admin/commission-rates"


@pytest.fixture
def thousand_versions(db_engine: Engine) -> Iterator[None]:
    """버전 1,000개를 하루 간격으로 넣습니다(2000-01-01부터). 정리는 db conftest가 합니다."""
    rows = [
        {
            "rate_basis_points": index % 10_000,
            "effective_from": FIRST_EFFECTIVE + timedelta(days=index),
            "created_by": "admin-perf",
            "created_at": FIRST_EFFECTIVE + timedelta(days=index) - timedelta(hours=1),
        }
        for index in range(VERSION_COUNT)
    ]
    with Session(db_engine) as session:
        session.execute(insert(CommissionRateVersion), rows)
        session.commit()
    yield


def _report(capsys: pytest.CaptureFixture[str], name: str, elapsed: float, target: float) -> None:
    verdict = "목표 충족" if elapsed <= target else "목표 초과(실패 아님, 단위 확인 때 보고)"
    with capsys.disabled():
        print(
            f"\n[perf] {name}: {elapsed:.3f}s (목표 {target}s, 실패 상한 {target * 10}s) {verdict}"
        )


@pytest.mark.usefixtures("thousand_versions")
def test_thousand_effective_rate_lookups(
    session_factory: Any, capsys: pytest.CaptureFixture[str]
) -> None:
    rng = random.Random(20261128)
    span_seconds = int(timedelta(days=VERSION_COUNT + 30).total_seconds())
    moments = [
        FIRST_EFFECTIVE + timedelta(seconds=rng.randrange(span_seconds))
        for _ in range(LOOKUP_COUNT)
    ]
    with session_factory() as session:
        started = time.perf_counter()
        found = [effective_rate_at(session, moment) for moment in moments]
        elapsed = time.perf_counter() - started
    _report(capsys, f"effective_rate_at x{LOOKUP_COUNT}", elapsed, LOOKUP_TARGET_SECONDS)
    # 결과가 실제로 맞는지 모두 확인합니다(빈 결과나 틀린 결과로 빨라지는 경우를 막음).
    for moment, version in zip(moments, found, strict=True):
        expected_index = min((moment - FIRST_EFFECTIVE).days, VERSION_COUNT - 1)
        assert version.effective_from == FIRST_EFFECTIVE + timedelta(days=expected_index)
    assert elapsed < LOOKUP_LIMIT_SECONDS


@pytest.mark.usefixtures("thousand_versions")
def test_list_and_register_request_times(
    db_engine: Engine, token_verifier: Any, issue_token: Any, capsys: pytest.CaptureFixture[str]
) -> None:
    headers = {"Authorization": f"Bearer {issue_token()}"}
    with TestClient(build_app(engine=db_engine, token_verifier=token_verifier)) as client:
        client.get("/health")  # 연결 풀 준비

        started = time.perf_counter()
        listed = client.get(RATES_PATH, headers=headers)
        list_elapsed = time.perf_counter() - started

        started = time.perf_counter()
        registered = client.post(
            RATES_PATH,
            json={"rate": "10", "effectiveFrom": "2095-01-01T00:00:00Z"},
            headers=headers,
        )
        register_elapsed = time.perf_counter() - started

    assert listed.status_code == 200
    assert len(listed.json()) == VERSION_COUNT
    assert registered.status_code == 201
    _report(capsys, "GET 목록(버전 1,000개)", list_elapsed, REQUEST_TARGET_SECONDS)
    _report(capsys, "POST 등록(버전 1,000개)", register_elapsed, REQUEST_TARGET_SECONDS)
    assert list_elapsed < REQUEST_LIMIT_SECONDS
    assert register_elapsed < REQUEST_LIMIT_SECONDS
