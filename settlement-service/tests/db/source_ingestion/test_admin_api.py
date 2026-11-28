"""관리자 API: 접근 통제, 격리 처리, 귀속 지정, 빈틈 확인 (BR1.6, BR3.3, BR4.2, BR8, NFR6.20~NFR6.25, FR23.3).

실제 MySQL이 필요합니다.
"""

from __future__ import annotations

import time
from collections.abc import Iterator
from typing import Any

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import text
from sqlalchemy.engine import Engine

from settlement.source_ingestion.api import router
from settlement.startup import build_app

from .conftest import payment_completed, payment_refunded, scalar, status_changed

pytestmark = pytest.mark.db

ADMIN_PATHS = [
    ("GET", "/api/v1/admin/quarantined-events", None),
    (
        "POST",
        "/api/v1/admin/quarantined-events/00000000-0000-0000-0000-000000000000/resolution",
        {"action": "EXCLUDE", "reason": "x"},
    ),
    ("GET", "/api/v1/admin/attribution-reviews", None),
    (
        "POST",
        "/api/v1/admin/attribution-reviews/1/resolve",
        {"resolution": "EXCLUDE", "reason": "x"},
    ),
    ("GET", "/api/v1/admin/reconciliation", None),
    ("POST", "/api/v1/admin/reconciliation/gaps/1/confirm-rollback", {"reason": "x"}),
]


@pytest.fixture
def app(db_engine: Engine, token_verifier: Any, settings: Any) -> FastAPI:
    return build_app(engine=db_engine, token_verifier=token_verifier, ingestion_settings=settings)


@pytest.fixture
def client(app: FastAPI) -> Iterator[TestClient]:
    with TestClient(app) as test_client:
        yield test_client


@pytest.fixture
def admin(issue_token: Any) -> dict[str, str]:
    return {"Authorization": f"Bearer {issue_token(sub='admin-9')}"}


def test_every_route_in_router_is_covered() -> None:
    declared = {(method, route.path) for route in router.routes for method in route.methods}  # type: ignore[attr-defined]
    assert len(declared) == len(ADMIN_PATHS)


@pytest.mark.parametrize(("method", "path", "body"), ADMIN_PATHS)
def test_admin_only(
    client: TestClient, issue_token: Any, method: str, path: str, body: Any
) -> None:
    assert client.request(method, path, json=body).status_code == 401
    for typ, extra in (("HOST", {"hostId": 7}), ("CUSTOMER", {})):
        token = issue_token(typ=typ, sub="u-1", **extra)
        response = client.request(
            method, path, json=body, headers={"Authorization": f"Bearer {token}"}
        )
        assert response.status_code == 403


def test_reason_is_required(client: TestClient, admin: dict[str, str]) -> None:
    response = client.post(
        "/api/v1/admin/reconciliation/gaps/1/confirm-rollback", json={"reason": ""}, headers=admin
    )
    assert response.status_code == 400


def test_exclude_quarantined_event_then_held_event_is_released(
    db_engine, client, admin, outbox, run, rate
) -> None:
    bad = outbox("PAYMENT_COMPLETED", payment_completed(amount="many"))
    outbox("RESERVATION_STATUS_CHANGED", status_changed())
    outbox("PAYMENT_REFUNDED", payment_refunded(), sequence=10)
    run()
    listed = client.get("/api/v1/admin/quarantined-events", headers=admin).json()
    assert [row["kind"] for row in listed] == ["MALFORMED", "HELD"]
    assert all("payload" not in row for row in listed)

    path = f"/api/v1/admin/quarantined-events/{bad['event_id']}/resolution"
    response = client.post(path, json={"action": "EXCLUDE", "reason": "잘못된 금액"}, headers=admin)
    assert response.status_code == 200
    assert response.json()["resolvedBy"] == "admin-9"
    assert (
        client.post(path, json={"action": "EXCLUDE", "reason": "again"}, headers=admin).status_code
        == 409
    )
    # 보류된 환불은 다시 처리되지만, 결제가 제외됐으므로 여전히 보류이고 행은 그대로 둡니다(BR3.4).
    held = client.get("/api/v1/admin/quarantined-events?kind=HELD", headers=admin).json()
    assert [(row["sequence"], row["status"]) for row in held] == [(10, "OPEN")]
    assert scalar(
        db_engine, "SELECT outcome FROM processed_event WHERE event_id = :id", id=bad["event_id"]
    ) == ("EXCLUDED")


def test_retry_still_failing_is_409(client, admin, outbox, run, rate) -> None:
    bad = outbox("PAYMENT_COMPLETED", payment_completed(amount="many"))
    run()
    response = client.post(
        f"/api/v1/admin/quarantined-events/{bad['event_id']}/resolution",
        json={"action": "RETRY", "reason": "다시"},
        headers=admin,
    )
    assert response.status_code == 409
    assert response.json()["code"] == "RETRY_FAILED"


def test_no_commission_rate_is_resolved_by_assigning_existing_version(
    db_engine, client, admin, outbox, run, session_factory
) -> None:
    from datetime import UTC, datetime

    from ..conftest import insert_version

    sent = outbox("PAYMENT_COMPLETED", payment_completed(paidAt="2019-06-01T00:00:00Z"))
    with session_factory() as session:
        later = insert_version(
            session,
            basis_points=1200,
            effective_from=datetime(2020, 1, 1, tzinfo=UTC),
            created_at=datetime(2020, 1, 1, tzinfo=UTC),
        )
    run()
    path = f"/api/v1/admin/quarantined-events/{sent['event_id']}/resolution"
    assert (
        client.post(path, json={"action": "RETRY", "reason": "x"}, headers=admin).status_code == 409
    )
    missing = client.post(
        path,
        json={"action": "RETRY", "reason": "x", "commissionRateVersionId": 999999},
        headers=admin,
    )
    assert missing.status_code == 400
    response = client.post(
        path,
        json={
            "action": "RETRY",
            "reason": "운영 전 결제, 첫 버전 적용",
            "commissionRateVersionId": later.id,
        },
        headers=admin,
    )
    assert response.status_code == 200
    got = scalar(
        db_engine,
        "SELECT CONCAT(commission_rate_version_id, ':', commission_rate_basis_points, ':', rate_assigned_by, ':', "
        "rate_assignment_reason) FROM source_transaction",
    )
    assert got == f"{later.id}:1200:admin-9:운영 전 결제, 첫 버전 적용"


def _review(outbox: Any, run: Any) -> int:
    outbox(
        "SETTLEMENT_BACKFILLED",
        {
            "reservationId": 301,
            "checkOutDate": "2026-12-10",
            "attribution": {"status": "NEEDS_REVIEW", "issues": ["MISSING_HOST_LINK"]},
        },
    )
    run()
    return 0


def attribute_body(**overrides: Any) -> dict[str, Any]:
    body = {
        "resolution": "ATTRIBUTE",
        "reason": "숙소 소유자 확인",
        "hostId": 21,
        "accommodationId": 11,
        "paymentId": 801,
        "paidAmount": 80000,
        "paidAt": "2026-10-01T00:00:00Z",
        "checkOutDate": "2026-12-10",
        "refundAmount": 0,
    }
    body.update(overrides)
    return body


def test_attribution_review_attribute_creates_admin_transaction(
    db_engine, client, admin, outbox, run, rate
) -> None:
    _review(outbox, run)
    reviews = client.get("/api/v1/admin/attribution-reviews", headers=admin).json()
    assert [row["issues"] for row in reviews] == [["MISSING_HOST_LINK"]]
    path = f"/api/v1/admin/attribution-reviews/{reviews[0]['id']}/resolve"
    missing = attribute_body()
    del missing["paidAt"]
    assert client.post(path, json=missing, headers=admin).status_code == 400
    assert (
        client.post(path, json=attribute_body(refundAmount=90000), headers=admin).status_code == 400
    )
    far = attribute_body(paidAt="9999-12-31T23:59:59Z")
    assert client.post(path, json=far, headers=admin).status_code == 400
    old = attribute_body(checkOutDate="0001-01-01")
    assert client.post(path, json=old, headers=admin).status_code == 400
    response = client.post(path, json=attribute_body(), headers=admin)
    assert response.status_code == 200
    assert response.json()["status"] == "ATTRIBUTED"
    got = scalar(
        db_engine, "SELECT CONCAT(origin, ':', created_by, ':', payment_id) FROM source_transaction"
    )
    assert got == "ADMIN:admin-9:801"
    assert client.post(path, json=attribute_body(), headers=admin).status_code == 409


def test_attribution_with_existing_payment_is_409(
    db_engine, client, admin, outbox, run, rate
) -> None:
    outbox("PAYMENT_COMPLETED", payment_completed(reservation_id=999, payment_id=801))
    _review(outbox, run)
    review_id = client.get("/api/v1/admin/attribution-reviews", headers=admin).json()[0]["id"]
    response = client.post(
        f"/api/v1/admin/attribution-reviews/{review_id}/resolve",
        json=attribute_body(),
        headers=admin,
    )
    assert response.status_code == 409
    assert response.json()["code"] == "PAYMENT_ALREADY_INGESTED"


def test_attribution_exclude_turns_held_refund_into_conflict(
    db_engine, client, admin, outbox, run, rate
) -> None:
    _review(outbox, run)
    outbox("PAYMENT_REFUNDED", payment_refunded(reservation_id=301, payment_id=801))
    run()
    review_id = client.get("/api/v1/admin/attribution-reviews", headers=admin).json()[0]["id"]
    response = client.post(
        f"/api/v1/admin/attribution-reviews/{review_id}/resolve",
        json={"resolution": "EXCLUDE", "reason": "결제 없음"},
        headers=admin,
    )
    assert response.status_code == 200
    kinds = client.get("/api/v1/admin/quarantined-events", headers=admin).json()
    assert [(row["kind"], row["reasonCode"]) for row in kinds] == [
        ("CONFLICT", "REFUND_WITHOUT_PAYMENT")
    ]


def test_confirm_rollback_only_for_expired_gap(db_engine, client, admin, outbox, run) -> None:
    outbox("RESERVATION_STATUS_CHANGED", status_changed(1), sequence=1)
    outbox("RESERVATION_STATUS_CHANGED", status_changed(3), sequence=3)
    run(gap_wait_seconds=1)
    path = "/api/v1/admin/reconciliation/gaps/2/confirm-rollback"
    assert (
        client.post(path, json={"reason": "롤백"}, headers=admin).json()["code"]
        == "GAP_NOT_EXPIRED"
    )
    time.sleep(1.2)
    run(gap_wait_seconds=1)
    response = client.post(path, json={"reason": "결제 실패로 롤백"}, headers=admin)
    assert response.status_code == 200
    assert response.json()["resolution"] == "ROLLBACK_CONFIRMED"
    assert client.post(path, json={"reason": "again"}, headers=admin).status_code == 409
    assert (
        client.post(
            "/api/v1/admin/reconciliation/gaps/99/confirm-rollback",
            json={"reason": "x"},
            headers=admin,
        ).status_code
        == 404
    )


def test_admin_action_while_ingestion_holds_lock_is_409(
    client, admin, outbox, run, session_factory
) -> None:
    bad = outbox("PAYMENT_COMPLETED", payment_completed(amount="many"))
    run()
    holder = session_factory()
    holder.execute(
        text("SELECT name FROM settlement_lock WHERE name = 'source_ingestion' FOR UPDATE")
    )
    try:
        response = client.post(
            f"/api/v1/admin/quarantined-events/{bad['event_id']}/resolution",
            json={"action": "EXCLUDE", "reason": "x"},
            headers=admin,
        )
    finally:
        holder.rollback()
        holder.close()
    assert response.status_code == 409
    assert response.json()["code"] == "INGESTION_BUSY"


def test_ingestion_not_configured_is_503(db_engine, token_verifier, admin) -> None:
    with TestClient(build_app(engine=db_engine, token_verifier=token_verifier)) as client:
        assert client.get("/api/v1/admin/reconciliation", headers=admin).status_code == 503
