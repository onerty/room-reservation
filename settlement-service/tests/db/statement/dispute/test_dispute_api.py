"""이의 API: 권한, 입력, 응답, 목록, 로그 (C7, C8, NFR6.31~NFR6.35, NFR7.74, NFR7.75).

실제 MySQL이 필요합니다.
"""

from __future__ import annotations

import logging
from collections.abc import Iterator
from datetime import UTC, datetime
from typing import Any

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import func, select

from settlement.dispute.api import admin_router, host_router
from settlement.dispute.models import DisputeStatusHistory, SettlementDispute
from settlement.startup import build_app
from settlement.statement.settings import StatementSettings

pytestmark = pytest.mark.db

SUBMIT = "/api/v1/host/statements/{}/disputes"
DECIDE = "/api/v1/admin/disputes/{}/decision"
LIST = "/api/v1/admin/disputes"
INT_MAX = 2**31 - 1


@pytest.fixture
def client(db_engine, token_verifier) -> Iterator[TestClient]:
    app = build_app(
        engine=db_engine,
        token_verifier=token_verifier,
        statement_settings=StatementSettings(
            operation_started_at=datetime(2025, 9, 30, 15, tzinfo=UTC)
        ),
    )
    with TestClient(app) as test_client:
        yield test_client


def bearer(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}"}


@pytest.fixture
def admin(issue_token: Any) -> dict[str, str]:
    return bearer(issue_token(sub="admin-7"))


@pytest.fixture
def host(issue_token: Any) -> Any:
    return lambda host_id=21: bearer(issue_token(typ="HOST", sub=f"h-{host_id}", hostId=host_id))


def _disputes(factory) -> int:
    with factory() as session:
        return session.scalar(select(func.count()).select_from(SettlementDispute))


def test_every_route_is_listed_and_none_deletes() -> None:
    declared = {
        (method, route.path)
        for router in (admin_router, host_router)
        for route in router.routes
        for method in route.methods  # type: ignore[attr-defined]
    }
    assert declared == {
        ("POST", "/api/v1/host/statements/{statement_id}/disputes"),
        ("GET", "/api/v1/admin/disputes"),
        ("POST", "/api/v1/admin/disputes/{dispute_id}/decision"),
    }


def test_roles(client, issue_token) -> None:
    routes = [
        ("POST", SUBMIT.format(1), {"content": "x"}, "HOST"),
        ("GET", LIST, None, "ADMIN"),
        ("POST", DECIDE.format(1), {"decision": "REJECT", "reason": "r"}, "ADMIN"),
    ]
    tokens = {
        "ADMIN": bearer(issue_token(sub="admin-1")),
        "HOST": bearer(issue_token(typ="HOST", sub="h-21", hostId=21)),
        "CUSTOMER": bearer(issue_token(typ="CUSTOMER", sub="u-1")),
    }
    for method, path, body, allowed in routes:
        assert client.request(method, path, json=body).status_code == 401
        for role, headers in tokens.items():
            if role != allowed:
                response = client.request(method, path, json=body, headers=headers)
                assert response.status_code == 403, (path, role)
                assert response.json()["code"] == "FORBIDDEN"


def test_submit_responses(client, host, factory, confirmed, tx, generate, statement) -> None:
    stmt = confirmed()
    tx(accommodation_id=12)
    generate()
    draft = statement(accommodation_id=12)
    for statement_id, headers in ((stmt.id, host(22)), (draft.id, host()), (999_999, host())):
        response = client.post(SUBMIT.format(statement_id), json={"content": "x"}, headers=headers)
        assert (response.status_code, response.json()["code"]) == (404, "NOT_FOUND")
    assert _disputes(factory) == 0
    created = client.post(SUBMIT.format(stmt.id), json={"content": "누락"}, headers=host())
    assert created.status_code == 201
    body = created.json()
    assert set(body) == {"id", "statementId", "status", "submittedAt"}
    assert (body["statementId"], body["status"]) == (stmt.id, "SUBMITTED")
    assert body["submittedAt"].endswith("Z")
    again = client.post(SUBMIT.format(stmt.id), json={"content": "또"}, headers=host())
    assert (again.status_code, again.json()["code"]) == (409, "DISPUTE_ALREADY_OPEN")


def test_decision_responses(client, admin, host, factory, confirmed, pay) -> None:
    stmt = confirmed()
    first = client.post(SUBMIT.format(stmt.id), json={"content": "a"}, headers=host()).json()
    approved = client.post(
        DECIDE.format(first["id"]),
        json={"decision": "APPROVE", "reason": "확인", "adjustmentAmount": -3000},
        headers=admin,
    )
    assert approved.status_code == 200
    body = approved.json()
    assert (
        body["status"],
        body["adjustmentAmount"],
        body["decisionReason"],
        body["decidedBy"],
    ) == (
        "APPROVED",
        -3000,
        "확인",
        "admin-7",
    )
    assert body["adjustmentId"] is not None and body["decidedAt"].endswith("Z")
    detail = client.get(f"/api/v1/host/statements/{stmt.id}", headers=host()).json()
    assert detail["totalAmount"] == 87000  # 호스트 상세에 조정이 보임(FR20.2)
    twice = client.post(
        DECIDE.format(first["id"]), json={"decision": "REJECT", "reason": "r"}, headers=admin
    )
    assert (twice.status_code, twice.json()["code"]) == (409, "DISPUTE_ALREADY_DECIDED")
    missing = client.post(
        DECIDE.format(999_999), json={"decision": "REJECT", "reason": "r"}, headers=admin
    )
    assert (missing.status_code, missing.json()["code"]) == (404, "NOT_FOUND")
    second = client.post(SUBMIT.format(stmt.id), json={"content": "b"}, headers=host()).json()
    pay(stmt)
    refused = client.post(
        DECIDE.format(second["id"]),
        json={"decision": "APPROVE", "reason": "r", "adjustmentAmount": 1},
        headers=admin,
    )
    assert (refused.status_code, refused.json()["code"]) == (409, "STATEMENT_ALREADY_PROCESSED")
    rejected = client.post(
        DECIDE.format(second["id"]),
        json={"decision": "REJECT", "reason": "지급 완료", "adjustmentAmount": None},
        headers=admin,
    )
    assert (rejected.status_code, rejected.json()["status"]) == (200, "REJECTED")
    with factory() as session:
        actors = [
            (h.to_status, h.actor_type, h.actor_id)
            for h in session.scalars(select(DisputeStatusHistory).order_by(DisputeStatusHistory.id))
        ]
    assert actors == [
        ("SUBMITTED", "HOST", "21"),
        ("APPROVED", "ADMIN", "admin-7"),
        ("SUBMITTED", "HOST", "21"),
        ("REJECTED", "ADMIN", "admin-7"),
    ]


@pytest.mark.parametrize(
    "body",
    [
        {"content": ""},
        {"content": "   \n "},
        {"content": "x" * 2001},
        {"content": 5},
        {"content": "x", "extra": 1},
        {},
    ],
)
def test_submit_input_is_validated(client, host, factory, confirmed, body) -> None:
    stmt = confirmed()
    response = client.post(SUBMIT.format(stmt.id), json=body, headers=host())
    assert (response.status_code, response.json()["code"]) == (400, "VALIDATION_ERROR")
    assert _disputes(factory) == 0


def test_submit_accepts_2000_characters(client, host, confirmed) -> None:
    response = client.post(
        SUBMIT.format(confirmed().id), json={"content": "가" * 2000}, headers=host()
    )
    assert response.status_code == 201


@pytest.mark.parametrize(
    "body",
    [
        {"decision": "APPROVE", "reason": "r"},
        {"decision": "APPROVE", "reason": "r", "adjustmentAmount": None},
        {"decision": "APPROVE", "reason": "r", "adjustmentAmount": 0},
        {"decision": "APPROVE", "reason": "r", "adjustmentAmount": INT_MAX + 1},
        {"decision": "APPROVE", "reason": "r", "adjustmentAmount": -INT_MAX - 1},
        {"decision": "APPROVE", "reason": "r", "adjustmentAmount": 1.5},
        {"decision": "APPROVE", "reason": "r", "adjustmentAmount": 10.0},
        {"decision": "APPROVE", "reason": "r", "adjustmentAmount": "10"},
        {"decision": "APPROVE", "reason": "r", "adjustmentAmount": True},
        {"decision": "REJECT", "reason": "r", "adjustmentAmount": 10},
        {"decision": "REJECT", "reason": ""},
        {"decision": "REJECT", "reason": "  "},
        {"decision": "REJECT", "reason": "x" * 501},
        {"decision": "REJECT"},
        {"decision": "HOLD", "reason": "r"},
        {"decision": "REJECT", "reason": "r", "note": "x"},
    ],
)
def test_decision_input_is_validated(client, admin, host, confirmed, body) -> None:
    created = client.post(SUBMIT.format(confirmed().id), json={"content": "c"}, headers=host())
    response = client.post(DECIDE.format(created.json()["id"]), json=body, headers=admin)
    assert (response.status_code, response.json()["code"]) == (400, "VALIDATION_ERROR")


@pytest.mark.parametrize("amount", [INT_MAX, -INT_MAX])
def test_decision_amount_bounds_are_accepted(client, admin, host, confirmed, amount) -> None:
    created = client.post(SUBMIT.format(confirmed().id), json={"content": "c"}, headers=host())
    response = client.post(
        DECIDE.format(created.json()["id"]),
        json={"decision": "APPROVE", "reason": "x" * 500, "adjustmentAmount": amount},
        headers=admin,
    )
    assert response.status_code == 200
    assert response.json()["adjustmentAmount"] == amount


def test_list_filters_and_pages(client, admin, host, confirmed) -> None:
    first = confirmed()
    second = confirmed(accommodation_id=12)
    a = client.post(SUBMIT.format(first.id), json={"content": "a"}, headers=host()).json()
    client.post(DECIDE.format(a["id"]), json={"decision": "REJECT", "reason": "r"}, headers=admin)
    b = client.post(SUBMIT.format(first.id), json={"content": "b"}, headers=host()).json()
    c = client.post(SUBMIT.format(second.id), json={"content": "c"}, headers=host()).json()

    def ids(query: str) -> list[int]:
        response = client.get(f"{LIST}{query}", headers=admin)
        assert response.status_code == 200
        return [row["id"] for row in response.json()]

    assert ids("") == [a["id"], b["id"], c["id"]]
    assert ids("?status=SUBMITTED") == [b["id"], c["id"]]
    assert ids(f"?statementId={first.id}") == [a["id"], b["id"]]
    assert ids("?limit=1&offset=2") == [c["id"]]
    row = client.get(f"{LIST}?statementId={second.id}", headers=admin).json()[0]
    assert {
        k: row[k] for k in ("accommodationId", "targetMonth", "statementStatus", "content")
    } == {
        "accommodationId": 12,
        "targetMonth": "2025-10",
        "statementStatus": "PAYOUT_PENDING",
        "content": "c",
    }
    for bad in ("?status=OPEN", "?limit=0", "?limit=201", "?offset=-1", "?statementId=x"):
        assert client.get(f"{LIST}{bad}", headers=admin).status_code == 400, bad


def test_log_lines_carry_ids_only(client, admin, host, confirmed, caplog) -> None:
    caplog.set_level(logging.INFO, logger="statement.dispute")
    stmt = confirmed()
    secret_content, secret_reason = "비밀내용-content", "비밀사유-reason"
    created = client.post(
        SUBMIT.format(stmt.id), json={"content": secret_content}, headers=host()
    ).json()
    client.post(SUBMIT.format(stmt.id), json={"content": secret_content}, headers=host())
    client.post(
        DECIDE.format(created["id"]),
        json={"decision": "APPROVE", "reason": secret_reason, "adjustmentAmount": 777777},
        headers=admin,
    )
    client.post(
        DECIDE.format(created["id"]),
        json={"decision": "REJECT", "reason": secret_reason},
        headers=admin,
    )
    other = client.post(SUBMIT.format(stmt.id), json={"content": "x"}, headers=host()).json()
    client.post(
        DECIDE.format(other["id"]),
        json={"decision": "REJECT", "reason": secret_reason},
        headers=admin,
    )
    lines = [r.getMessage() for r in caplog.records if r.name == "statement.dispute"]
    assert (
        lines[0]
        == f"statement.dispute result=submitted disputeId={created['id']} statementId={stmt.id}"
    )
    assert (
        lines[1] == f"statement.dispute result=rejected statementId={stmt.id} reason=already_open"
    )
    assert lines[2].startswith(
        f"statement.dispute result=approved disputeId={created['id']} statementId={stmt.id} adjustmentId="
    )
    assert lines[3] == (
        f"statement.dispute result=decision_refused disputeId={created['id']} reason=already_decided"
    )
    assert lines[5] == (
        f"statement.dispute result=rejected_decision disputeId={other['id']} statementId={stmt.id}"
    )
    joined = "\n".join(lines)
    for secret in (secret_content, secret_reason, "777777"):
        assert secret not in joined
