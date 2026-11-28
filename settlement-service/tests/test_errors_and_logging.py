"""오류 형식·요청 ID·로그 (NFR3.7, NFR3.8, NFR6.7, NFR6.8, BR4.3). DB 없이 테스트용 경로로 실행합니다."""

from __future__ import annotations

import logging
import re
import time
from typing import Any

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from pydantic import BaseModel, ConfigDict

from settlement.request_context import (
    LOG_FORMAT,
    RequestIdFilter,
    UtcFormatter,
    clean,
    configure_logging,
)
from settlement.startup import StartupError, create_app

RATES_PATH = "/api/v1/admin/commission-rates"
REQUEST_ID = re.compile(r"[0-9a-f]{32}")


class _Body(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    value: int


@pytest.fixture
def app(app_without_db: FastAPI) -> FastAPI:
    def boom() -> None:
        raise RuntimeError("SELECT secret FROM internal_table")

    def validate(body: _Body) -> dict[str, int]:
        return {"value": body.value}

    app_without_db.add_api_route("/test/boom", boom, methods=["GET"])
    app_without_db.add_api_route("/test/validate", validate, methods=["POST"])
    return app_without_db


def test_framework_validation_error_becomes_400(app: FastAPI) -> None:
    response = TestClient(app).post("/test/validate", json={"value": "x", "extra": 1})
    assert response.status_code == 400
    assert response.json() == {
        "code": "VALIDATION_ERROR",
        "message": "요청 형식이 올바르지 않습니다",
    }


def test_unhandled_error_is_500_without_internals_and_logged_with_request_id(
    app: FastAPI, request_id_logs: pytest.LogCaptureFixture
) -> None:
    response = TestClient(app).get("/test/boom")
    assert response.status_code == 500
    assert response.json() == {"code": "INTERNAL_ERROR", "message": "서버 내부 오류가 발생했습니다"}
    assert "SELECT" not in response.text
    request_id = response.headers["X-Request-ID"]
    errors = [r for r in request_id_logs.records if r.levelno == logging.ERROR]
    assert len(errors) == 1
    assert errors[0].request_id == request_id
    assert errors[0].getMessage().startswith("request.failed error=RuntimeError")
    assert errors[0].exc_info is not None  # 스택은 로그에만 남습니다


def test_incoming_request_id_header_is_ignored(
    app: FastAPI, request_id_logs: pytest.LogCaptureFixture
) -> None:
    response = TestClient(app).get("/test/boom", headers={"X-Request-ID": "attacker-chosen"})
    request_id = response.headers["X-Request-ID"]
    assert request_id != "attacker-chosen"
    assert REQUEST_ID.fullmatch(request_id)
    assert "attacker-chosen" not in request_id_logs.text


def test_each_request_gets_a_new_request_id(app: FastAPI) -> None:
    client = TestClient(app)
    first = client.get("/health-missing").headers["X-Request-ID"]
    second = client.get("/health-missing").headers["X-Request-ID"]
    assert first != second


def test_auth_rejection_is_logged_with_reason_but_no_token(
    app: FastAPI, issue_token: Any, request_id_logs: pytest.LogCaptureFixture
) -> None:
    token = issue_token(exp=int(time.time()) - 1)
    response = TestClient(app).get(RATES_PATH, headers={"Authorization": f"Bearer {token}"})
    assert response.status_code == 401
    warnings = [r for r in request_id_logs.records if r.name == "settlement.auth"]
    assert [r.getMessage() for r in warnings] == [f"auth.rejected reason=expired path={RATES_PATH}"]
    assert warnings[0].levelno == logging.WARNING
    assert token not in request_id_logs.text
    assert token.split(".")[2] not in request_id_logs.text  # 서명도 남기지 않음


def test_forbidden_is_logged_as_forbidden_typ(
    app: FastAPI, issue_token: Any, request_id_logs: pytest.LogCaptureFixture
) -> None:
    token = issue_token(typ="CUSTOMER")
    TestClient(app).get(RATES_PATH, headers={"Authorization": f"Bearer {token}"})
    assert "auth.rejected reason=forbidden_typ" in request_id_logs.text
    assert token not in request_id_logs.text


def test_unknown_path_and_undefined_methods(app: FastAPI) -> None:
    client = TestClient(app)
    missing = client.get("/nowhere")
    assert missing.status_code == 404
    assert missing.json() == {"code": "NOT_FOUND", "message": "찾을 수 없습니다"}
    for method in ("PUT", "PATCH", "DELETE"):
        response = client.request(method, RATES_PATH)
        assert response.status_code == 405
        assert response.json()["code"] == "METHOD_NOT_ALLOWED"


def test_health_is_503_when_database_unreachable(
    app: FastAPI, request_id_logs: pytest.LogCaptureFixture
) -> None:
    response = TestClient(app).get("/health")
    assert response.status_code == 503
    assert response.json() == {"status": "unavailable"}
    assert "health.db_unavailable" in request_id_logs.text
    assert "nopass" not in request_id_logs.text


def test_log_line_format_and_newline_removal() -> None:
    record = logging.LogRecord("settlement.test", logging.INFO, __file__, 1, "%s", ("a\nb",), None)
    RequestIdFilter().filter(record)
    line = UtcFormatter(LOG_FORMAT).format(record)
    assert re.fullmatch(
        r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z INFO settlement\.test request_id=- a\nb", line
    )
    assert clean("x\r\ny\tz") == "x  y z"


def test_configure_logging_installs_one_handler() -> None:
    configure_logging()
    configure_logging()
    marked = [h for h in logging.getLogger().handlers if getattr(h, "_settlement_handler", False)]
    assert len(marked) == 1


def test_startup_failure_stops_app_and_logs_cause(
    request_id_logs: pytest.LogCaptureFixture,
) -> None:
    app = create_app(environ={"SETTLEMENT_DB_URL": "mysql+pymysql://u:s3cret@127.0.0.1:1/x"})
    with pytest.raises(StartupError) as info, TestClient(app):
        pass
    assert info.value.step == "config"
    assert "startup.failed step=config" in request_id_logs.text
    assert "s3cret" not in request_id_logs.text


def test_main_module_exposes_app_without_connecting() -> None:
    import settlement.main

    assert isinstance(settlement.main.app, FastAPI)
