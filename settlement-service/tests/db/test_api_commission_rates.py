"""수수료율 관리 API (FR12.1~FR12.3, NFR3.2, NFR3.3, NFR5.1, NFR5.3, NFR6.1, NFR6.6). 실제 MySQL이 필요합니다."""

from __future__ import annotations

import logging
import time
from collections.abc import Iterator
from datetime import UTC, datetime
from typing import Any

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import event, func, select
from sqlalchemy.engine import Engine
from sqlalchemy.exc import OperationalError

from conftest import generate_rsa_key
from settlement.commission_policy.models import CommissionRateVersion
from settlement.startup import build_app

from .conftest import insert_version

pytestmark = pytest.mark.db

RATES_PATH = "/api/v1/admin/commission-rates"
FUTURE = "2090-10-01T00:00:00Z"
FUTURE_KST = "2090-11-01T09:00:00+09:00"  # = 2090-11-01T00:00:00Z


@pytest.fixture
def app(db_engine: Engine, token_verifier: Any) -> FastAPI:
    return build_app(engine=db_engine, token_verifier=token_verifier)


@pytest.fixture
def client(app: FastAPI) -> Iterator[TestClient]:
    with TestClient(app) as test_client:
        yield test_client


def _auth(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}"}


@pytest.fixture
def admin(issue_token: Any) -> dict[str, str]:
    return _auth(issue_token(sub="admin-7"))


def _count(session_factory: Any) -> int:
    with session_factory() as session:
        return session.execute(select(func.count()).select_from(CommissionRateVersion)).scalar_one()


# ---------- 정상 경로 ----------


def test_admin_registers_version_and_gets_201(client: TestClient, admin: dict[str, str]) -> None:
    response = client.post(
        RATES_PATH, json={"rate": "10.5", "effectiveFrom": FUTURE}, headers=admin
    )
    assert response.status_code == 201
    body = response.json()
    assert set(body) == {"id", "rate", "effectiveFrom", "createdBy", "createdAt"}
    assert isinstance(body["id"], int)
    assert body["rate"] == "10.50"
    assert body["effectiveFrom"] == "2090-10-01T00:00:00Z"
    assert body["createdBy"] == "admin-7"
    assert body["createdAt"].endswith("Z")


def test_offset_time_is_stored_and_returned_in_utc(
    client: TestClient, admin: dict[str, str]
) -> None:
    response = client.post(
        RATES_PATH, json={"rate": "12", "effectiveFrom": FUTURE_KST}, headers=admin
    )
    assert response.status_code == 201
    assert response.json()["effectiveFrom"] == "2090-11-01T00:00:00Z"


def test_list_returns_versions_newest_effective_first(
    client: TestClient, admin: dict[str, str]
) -> None:
    for rate, moment in [("10", FUTURE), ("12", FUTURE_KST), ("9.99", "2091-01-01T00:00:00Z")]:
        assert (
            client.post(
                RATES_PATH, json={"rate": rate, "effectiveFrom": moment}, headers=admin
            ).status_code
            == 201
        )
    response = client.get(RATES_PATH, headers=admin)
    assert response.status_code == 200
    listed = response.json()
    assert [item["effectiveFrom"] for item in listed] == [
        "2091-01-01T00:00:00Z",
        "2090-11-01T00:00:00Z",
        "2090-10-01T00:00:00Z",
    ]
    assert [item["rate"] for item in listed] == ["9.99", "12.00", "10.00"]


def test_list_is_empty_without_versions(client: TestClient, admin: dict[str, str]) -> None:
    response = client.get(RATES_PATH, headers=admin)
    assert response.status_code == 200
    assert response.json() == []


# ---------- 권한·인증 (NFR6.1) ----------


@pytest.mark.parametrize(("typ", "extra"), [("CUSTOMER", {}), ("HOST", {"hostId": 3})])
@pytest.mark.parametrize("method", ["GET", "POST"])
def test_non_admin_is_403_and_nothing_saved(
    client: TestClient,
    session_factory: Any,
    issue_token: Any,
    typ: str,
    extra: dict[str, Any],
    method: str,
) -> None:
    headers = _auth(issue_token(sub=f"{typ.lower()}-1", typ=typ, **extra))
    response = client.request(
        method, RATES_PATH, json={"rate": "10", "effectiveFrom": FUTURE}, headers=headers
    )
    assert response.status_code == 403
    assert response.json() == {"code": "FORBIDDEN", "message": "권한이 없습니다"}
    assert _count(session_factory) == 0


def test_missing_token_is_401(client: TestClient, session_factory: Any) -> None:
    response = client.post(RATES_PATH, json={"rate": "10", "effectiveFrom": FUTURE})
    assert response.status_code == 401
    assert response.json()["code"] == "UNAUTHORIZED"
    assert client.get(RATES_PATH).status_code == 401
    assert _count(session_factory) == 0


def test_expired_foreign_signed_and_wrong_issuer_tokens_are_401(
    client: TestClient, issue_token: Any
) -> None:
    now = int(time.time())
    tokens = [
        issue_token(iat=now - 60, exp=now - 1),
        issue_token(key=generate_rsa_key()),
        issue_token(iss="someone-else"),
    ]
    for token in tokens:
        assert client.get(RATES_PATH, headers=_auth(token)).status_code == 401


# ---------- 입력 검증 (NFR6.6, BR1.1, BR2.6) ----------


@pytest.mark.parametrize(
    "body",
    [
        {"rate": "10", "effectiveFrom": FUTURE, "extra": 1},
        {"rate": None, "effectiveFrom": FUTURE},
        {"rate": 10, "effectiveFrom": FUTURE},
        {"rate": "10", "effectiveFrom": "2090-10-01T00:00:00"},
        {"rate": "100", "effectiveFrom": FUTURE},
        {"rate": "10"},
        {"rate": "10", "effectiveFrom": "2090-10-01T00:00:00.5Z"},
    ],
    ids=[
        "unknown-field",
        "null-rate",
        "numeric-rate",
        "no-timezone",
        "rate-100",
        "missing",
        "fraction",
    ],
)
def test_invalid_body_is_400_and_nothing_saved(
    client: TestClient, admin: dict[str, str], session_factory: Any, body: dict[str, Any]
) -> None:
    response = client.post(RATES_PATH, json=body, headers=admin)
    assert response.status_code == 400
    assert response.json() == {
        "code": "VALIDATION_ERROR",
        "message": "요청 형식이 올바르지 않습니다",
    }
    assert _count(session_factory) == 0


# ---------- 규칙 위반 409 (BR2.2, BR2.4, NFR3.2) ----------


def test_past_time_after_first_version_is_409_already_effective(
    client: TestClient, admin: dict[str, str], db_session: Any
) -> None:
    insert_version(
        db_session,
        basis_points=1000,
        effective_from=datetime(2001, 1, 1, tzinfo=UTC),
        created_at=datetime(2001, 1, 1, tzinfo=UTC),
    )
    response = client.post(
        RATES_PATH, json={"rate": "12", "effectiveFrom": "2002-01-01T00:00:00Z"}, headers=admin
    )
    assert response.status_code == 409
    assert response.json()["code"] == "COMMISSION_RATE_ALREADY_EFFECTIVE"


def test_first_version_may_start_in_the_past(client: TestClient, admin: dict[str, str]) -> None:
    response = client.post(
        RATES_PATH, json={"rate": "10", "effectiveFrom": "2001-01-01T00:00:00Z"}, headers=admin
    )
    assert response.status_code == 201


def test_same_body_twice_is_201_then_409_and_one_saved(
    client: TestClient, admin: dict[str, str], session_factory: Any
) -> None:
    body = {"rate": "10", "effectiveFrom": FUTURE}
    assert client.post(RATES_PATH, json=body, headers=admin).status_code == 201
    second = client.post(RATES_PATH, json=body, headers=admin)
    assert second.status_code == 409
    assert second.json() == {
        "code": "COMMISSION_RATE_DUPLICATE_EFFECTIVE_FROM",
        "message": "같은 적용 시작 시각의 버전이 이미 있습니다",
    }
    assert _count(session_factory) == 1


# ---------- 수정·삭제 없음 (NFR5.1, BR2.1) ----------


@pytest.mark.parametrize("method", ["PUT", "PATCH", "DELETE"])
def test_update_and_delete_methods_are_405(
    client: TestClient, admin: dict[str, str], db_session: Any, method: str
) -> None:
    insert_version(
        db_session,
        basis_points=1000,
        effective_from=datetime(2090, 1, 1, tzinfo=UTC),
        created_at=datetime(2026, 1, 1, tzinfo=UTC),
    )
    response = client.request(method, RATES_PATH, json={"rate": "1"}, headers=admin)
    assert response.status_code == 405
    assert response.json()["code"] == "METHOD_NOT_ALLOWED"
    listed = client.get(RATES_PATH, headers=admin).json()
    assert [item["rate"] for item in listed] == ["10.00"]


# ---------- 트랜잭션 (NFR3.3) ----------


def test_db_error_right_before_insert_is_500_and_nothing_saved(
    client: TestClient, admin: dict[str, str], db_engine: Engine, session_factory: Any
) -> None:
    def fail_insert(_conn: Any, _cursor: Any, statement: str, *_args: Any) -> None:
        if statement.lstrip().upper().startswith("INSERT INTO COMMISSION_RATE_VERSION"):
            raise OperationalError(statement, None, Exception("injected failure"))

    event.listen(db_engine, "before_cursor_execute", fail_insert)
    try:
        response = client.post(
            RATES_PATH, json={"rate": "10", "effectiveFrom": FUTURE}, headers=admin
        )
    finally:
        event.remove(db_engine, "before_cursor_execute", fail_insert)
    assert response.status_code == 500
    assert response.json()["code"] == "INTERNAL_ERROR"
    assert "injected" not in response.text
    assert _count(session_factory) == 0


# ---------- 감사 로그 (NFR5.3, BR2.7) ----------


def test_registration_logs_one_info_line_with_fields_and_request_id(
    client: TestClient, admin: dict[str, str], request_id_logs: pytest.LogCaptureFixture
) -> None:
    response = client.post(
        RATES_PATH, json={"rate": "10.5", "effectiveFrom": FUTURE}, headers=admin
    )
    assert response.status_code == 201
    registered = [
        r
        for r in request_id_logs.records
        if r.name == "settlement.commission_policy"
        and "commission_rate.registered" in r.getMessage()
    ]
    assert len(registered) == 1
    record = registered[0]
    assert record.levelno == logging.INFO
    message = record.getMessage()
    assert f"versionId={response.json()['id']}" in message
    assert "rate=10.50" in message
    assert "effectiveFrom=2090-10-01T00:00:00Z" in message
    assert "createdBy=admin-7" in message
    assert record.request_id == response.headers["X-Request-ID"]


def test_rejected_registration_logs_code(
    client: TestClient, admin: dict[str, str], request_id_logs: pytest.LogCaptureFixture
) -> None:
    body = {"rate": "10", "effectiveFrom": FUTURE}
    client.post(RATES_PATH, json=body, headers=admin)
    response = client.post(RATES_PATH, json=body, headers=admin)
    assert response.status_code == 409
    rejected = [r for r in request_id_logs.records if "commission_rate.rejected" in r.getMessage()]
    assert len(rejected) == 1
    assert "code=COMMISSION_RATE_DUPLICATE_EFFECTIVE_FROM" in rejected[0].getMessage()
    assert rejected[0].request_id == response.headers["X-Request-ID"]
