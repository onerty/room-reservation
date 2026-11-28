"""정산서 API: 권한, 입력, 조회, 근거, 이력, 기한 초과 (BR7, BR9, FR11, FR20, FR22, NFR6.26~NFR6.30).

실제 MySQL이 필요합니다.
"""

from __future__ import annotations

from collections.abc import Iterator
from datetime import UTC, date, datetime
from typing import Any

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import update

from settlement.startup import build_app
from settlement.statement.api import admin_router, host_router
from settlement.statement.models import SettlementStatement
from settlement.statement.settings import StatementSettings

pytestmark = pytest.mark.db

ADMIN_ROUTES = [
    ("GET", "/api/v1/admin/statements", None),
    ("GET", "/api/v1/admin/statements/1", None),
    ("POST", "/api/v1/admin/statements/drafts", {"targetMonth": "2025-10"}),
    ("POST", "/api/v1/admin/statements/1/confirm", None),
    ("POST", "/api/v1/admin/statements/1/payout-records", {"recordType": "PAID"}),
]
HOST_ROUTES = [("GET", "/api/v1/host/statements", None), ("GET", "/api/v1/host/statements/1", None)]


@pytest.fixture
def app(db_engine, token_verifier) -> FastAPI:
    return build_app(
        engine=db_engine,
        token_verifier=token_verifier,
        statement_settings=StatementSettings(
            operation_started_at=datetime(2025, 9, 30, 15, tzinfo=UTC)
        ),
    )


@pytest.fixture
def client(app: FastAPI) -> Iterator[TestClient]:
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


def test_every_route_is_listed() -> None:
    declared = {
        (m, r.path)
        for router in (admin_router, host_router)
        for r in router.routes
        for m in r.methods
    }  # type: ignore[attr-defined]
    assert len(declared) == len(ADMIN_ROUTES) + len(HOST_ROUTES)


@pytest.mark.parametrize(("method", "path", "body"), ADMIN_ROUTES)
def test_admin_routes_require_admin(client, issue_token, method, path, body) -> None:
    assert client.request(method, path, json=body).status_code == 401
    for typ, extra in (("HOST", {"hostId": 21}), ("CUSTOMER", {})):
        headers = bearer(issue_token(typ=typ, sub="u-1", **extra))
        assert (
            client.request(
                method, path, json=body, headers={**headers, "If-Match": "1"}
            ).status_code
            == 403
        )


@pytest.mark.parametrize(("method", "path", "body"), HOST_ROUTES)
def test_host_routes_require_host(client, issue_token, method, path, body) -> None:
    assert client.request(method, path).status_code == 401
    for typ in ("ADMIN", "CUSTOMER"):
        assert (
            client.request(
                method, path, headers=bearer(issue_token(typ=typ, sub="u-1"))
            ).status_code
            == 403
        )


def test_admin_flow_generate_confirm_pay(client, admin, tx, refund) -> None:
    t = tx(100000, basis_points=1050)
    refund(t, 10000)
    generated = client.post(
        "/api/v1/admin/statements/drafts", json={"targetMonth": "2025-10"}, headers=admin
    )
    assert generated.status_code == 200
    assert generated.json() == {
        "targetMonth": "2025-10",
        "created": 1,
        "refreshed": 0,
        "carryovers": 0,
        "failed": 0,
        "completed": True,
    }
    listed = client.get(
        "/api/v1/admin/statements?targetMonth=2025-10&status=DRAFT", headers=admin
    ).json()
    assert [(s["status"], s["totalAmount"], s["overdue"]) for s in listed] == [
        ("DRAFT", 80550, True)
    ]
    sid = listed[0]["id"]
    detail = client.get(f"/api/v1/admin/statements/{sid}", headers=admin)
    etag = detail.headers["ETag"]
    version = int(etag.strip('"'))
    body = detail.json()
    line = body["lineItems"][0]
    assert (line["appliedRate"], line["commission"], line["payoutAmount"]) == ("10.50", 9450, 80550)
    assert line["refunds"]["sourceRefunds"][0]["amount"] == 10000
    assert line["refunds"]["backfilledRefundAmount"] == 0
    assert body["reconciliationWarnings"] == [
        {"type": "INGESTION_NOT_CONFIGURED", "scope": "GLOBAL", "count": 1, "ids": []}
    ]
    assert body["statusHistory"][0]["cause"] == "CREATED"
    assert (
        client.post(
            f"/api/v1/admin/statements/{sid}/confirm",
            headers={**admin, "If-Match": f'"{version + 1}"'},
        ).json()["code"]
        == "STATEMENT_VERSION_CONFLICT"
    )
    confirmed = client.post(
        f"/api/v1/admin/statements/{sid}/confirm", headers={**admin, "If-Match": etag}
    )
    assert confirmed.status_code == 200
    assert (confirmed.json()["status"], confirmed.headers["ETag"]) == (
        "PAYOUT_PENDING",
        f'"{version + 1}"',
    )
    paid = client.post(
        f"/api/v1/admin/statements/{sid}/payout-records",
        json={"recordType": "PAID", "memo": "송금 완료"},
        headers={**admin, "If-Match": confirmed.headers["ETag"]},
    )
    assert paid.status_code == 201
    assert (paid.json()["processedAmount"], paid.json()["recordedBy"], paid.json()["status"]) == (
        80550,
        "admin-7",
        "PAID",
    )
    history = client.get(f"/api/v1/admin/statements/{sid}", headers=admin).json()["statusHistory"]
    assert [(h["cause"], h["actorType"], h["actorId"]) for h in history] == [
        ("CREATED", "ADMIN", "admin-7"),
        ("CONFIRMED", "ADMIN", "admin-7"),
        ("PAID", "ADMIN", "admin-7"),
    ]


def test_confirm_with_related_warning_needs_reason(client, admin, tx, quarantine) -> None:
    tx()
    client.post("/api/v1/admin/statements/drafts", json={"targetMonth": "2025-10"}, headers=admin)
    sid = client.get("/api/v1/admin/statements", headers=admin).json()[0]["id"]
    quarantine({"accommodationId": 11})
    etag = client.get(f"/api/v1/admin/statements/{sid}", headers=admin).headers["ETag"]
    blocked = client.post(
        f"/api/v1/admin/statements/{sid}/confirm", headers={**admin, "If-Match": etag}
    )
    assert blocked.status_code == 409
    assert blocked.json()["code"] == "RECONCILIATION_WARNING"
    assert blocked.json()["reconciliationWarnings"][0]["scope"] == "RELATED"
    blank = client.post(
        f"/api/v1/admin/statements/{sid}/confirm",
        json={"overrideReason": "   "},
        headers={**admin, "If-Match": etag},
    )
    assert blank.status_code == 400
    ok = client.post(
        f"/api/v1/admin/statements/{sid}/confirm",
        json={"overrideReason": "  금액 확인함 "},
        headers={**admin, "If-Match": etag},
    )
    assert ok.status_code == 200
    assert ok.json()["confirmOverrideReason"] == "금액 확인함"


@pytest.mark.parametrize(
    ("path", "body", "headers"),
    [
        ("/api/v1/admin/statements/drafts", {"targetMonth": "2025-13"}, {}),
        ("/api/v1/admin/statements/drafts", {"targetMonth": "2025-10", "extra": 1}, {}),
        ("/api/v1/admin/statements/drafts", {"targetMonth": "2025-09"}, {}),  # 운영 시작 전 달
        ("/api/v1/admin/statements/drafts", {"targetMonth": "2099-01"}, {}),  # 끝나지 않은 달
        ("/api/v1/admin/statements/1/confirm", None, {}),  # If-Match 없음
        ("/api/v1/admin/statements/1/confirm", None, {"If-Match": "abc"}),
        ("/api/v1/admin/statements/1/payout-records", {"recordType": "DONE"}, {"If-Match": "1"}),
        (
            "/api/v1/admin/statements/1/payout-records",
            {"recordType": "PAID", "memo": "x" * 501},
            {"If-Match": "1"},
        ),
    ],
)
def test_invalid_input_is_400(client, admin, path, body, headers) -> None:
    response = client.post(path, json=body, headers={**admin, **headers})
    assert response.status_code == 400
    assert response.json()["code"] == "VALIDATION_ERROR"


def test_list_query_validation(client, admin) -> None:
    assert client.get("/api/v1/admin/statements?limit=201", headers=admin).status_code == 400
    assert (
        client.get("/api/v1/admin/statements?targetMonth=2025/10", headers=admin).status_code == 400
    )
    assert client.get("/api/v1/admin/statements?status=DONE", headers=admin).status_code == 400
    assert client.get("/api/v1/admin/statements/999999", headers=admin).status_code == 404


def test_host_sees_only_own_confirmed_statements(
    client, admin, host, tx, generate, statement, confirm
) -> None:
    tx(accommodation_id=11, host_id=21)
    tx(accommodation_id=11, host_id=22)  # 같은 숙소, 소유가 바뀐 뒤의 호스트(FR11.3)
    tx(accommodation_id=12, host_id=21, check_out=date(2025, 11, 2))
    generate()
    mine = statement(host_id=21)
    other = statement(host_id=22)
    assert client.get("/api/v1/host/statements", headers=host(21)).json() == []  # 초안은 안 보임
    assert client.get(f"/api/v1/host/statements/{mine.id}", headers=host(21)).status_code == 404
    confirm(mine)
    confirm(other)
    listed = client.get("/api/v1/host/statements", headers=host(21)).json()
    assert [s["id"] for s in listed] == [mine.id]
    assert "overdue" not in listed[0]
    detail = client.get(f"/api/v1/host/statements/{mine.id}", headers=host(21)).json()
    assert detail["lineItems"][0]["payoutAmount"] == 90000
    assert "statusHistory" not in detail and "reconciliationWarnings" not in detail
    assert client.get(f"/api/v1/host/statements/{other.id}", headers=host(21)).status_code == 404
    assert client.get(f"/api/v1/host/statements/{mine.id}", headers=host(22)).status_code == 404


def test_backfilled_refund_breakdown(
    client, host, tx, refund, generate, statement, confirm
) -> None:
    t = tx(100000, backfilled=30000, origin="BACKFILL")
    r = refund(t, 10000)
    generate()
    stmt = confirm(statement())
    line = client.get(f"/api/v1/host/statements/{stmt.id}", headers=host()).json()["lineItems"][0]
    assert line["refundAmountTotal"] == 40000  # Q4: 합계에 초기 반영 합산 포함
    assert line["refunds"] == {
        "backfilledRefundAmount": 30000,
        "sourceRefunds": [
            {"refundId": r.refund_id, "amount": 10000, "canceledAt": "2025-10-20T00:00:00Z"}
        ],
    }
    assert line["sourceTransactionId"] == t.id
    assert line["appliedRateVersionId"] == t.commission_rate_version_id


def test_overdue_filter(client, admin, tx, generate, factory) -> None:
    tx()
    generate()
    assert len(client.get("/api/v1/admin/statements?overdue=true", headers=admin).json()) == 1
    with factory() as session, session.begin():
        session.execute(update(SettlementStatement).values(payout_due_date=date(2099, 1, 10)))
    assert client.get("/api/v1/admin/statements?overdue=true", headers=admin).json() == []
    assert (
        client.get("/api/v1/admin/statements?overdue=false", headers=admin).json()[0]["overdue"]
        is False
    )


def test_generate_while_jobs_locked_is_409(client, admin, db_engine) -> None:
    from settlement.statement.jobs_lock import statement_job_lock

    with statement_job_lock(db_engine):
        response = client.post(
            "/api/v1/admin/statements/drafts", json={"targetMonth": "2025-10"}, headers=admin
        )
    assert response.status_code == 409
    assert response.json()["code"] == "STATEMENT_JOBS_BUSY"


def test_host_adjustments_hide_admin_identity(
    client, admin, host, tx, refund, generate, statement, confirm, reflect
) -> None:
    t = tx()
    generate()
    stmt = confirm(statement())
    refund(t, 10000)
    reflect()
    host_adjustment = client.get(f"/api/v1/host/statements/{stmt.id}", headers=host()).json()[
        "adjustments"
    ][0]
    assert "createdBy" not in host_adjustment
    assert set(host_adjustment) >= {
        "adjustmentType",
        "sourceType",
        "sourceId",
        "amount",
        "reason",
        "sourceTransactionId",
    }
    admin_adjustment = client.get(f"/api/v1/admin/statements/{stmt.id}", headers=admin).json()[
        "adjustments"
    ][0]
    assert admin_adjustment["createdBy"] == "system"
