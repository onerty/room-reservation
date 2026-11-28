"""요청 문맥: 요청 ID, 로그 형식, 처리되지 않은 오류 (observability-design 1·2절, NFR3.7).

- 요청 ID는 서비스가 요청마다 새로 만듭니다(무작위 128비트, 16진수 32자). 들어온 `X-Request-ID`는 쓰지 않습니다.
- 로그 한 줄 형식: `시각(UTC) 수준 로거 request_id=<ID> <메시지> key=value ...`
- 처리되지 않은 오류는 ERROR 로그(스택, 요청 ID)를 남기고 500 `INTERNAL_ERROR`로 응답합니다.
"""

from __future__ import annotations

import logging
import secrets
import sys
from contextvars import ContextVar
from datetime import UTC, datetime
from typing import Any

from starlette.datastructures import MutableHeaders
from starlette.responses import JSONResponse
from starlette.types import ASGIApp, Message, Receive, Scope, Send

REQUEST_ID_HEADER = "X-Request-ID"
NO_REQUEST = "-"

_request_id: ContextVar[str] = ContextVar("settlement_request_id", default=NO_REQUEST)

logger = logging.getLogger("settlement.request")
access_logger = logging.getLogger("settlement.access")

INTERNAL_ERROR_BODY = {"code": "INTERNAL_ERROR", "message": "서버 내부 오류가 발생했습니다"}


def current_request_id() -> str:
    return _request_id.get()


def new_request_id() -> str:
    return secrets.token_hex(16)


def clean(value: object) -> str:
    """로그 값에서 줄바꿈과 제어 문자를 지웁니다(로그 위조 방지)."""
    return "".join(ch if ch.isprintable() else " " for ch in str(value))


class RequestIdFilter(logging.Filter):
    """모든 로그 레코드에 `request_id`를 붙입니다. 요청 밖에서는 `-`입니다."""

    def filter(self, record: logging.LogRecord) -> bool:
        if not hasattr(record, "request_id"):
            record.request_id = current_request_id()
        return True


class UtcFormatter(logging.Formatter):
    def formatTime(self, record: logging.LogRecord, datefmt: str | None = None) -> str:  # noqa: N802
        moment = datetime.fromtimestamp(record.created, UTC)
        return moment.replace(tzinfo=None).isoformat(timespec="milliseconds") + "Z"


LOG_FORMAT = "%(asctime)s %(levelname)s %(name)s request_id=%(request_id)s %(message)s"
_HANDLER_MARK = "_settlement_handler"


def configure_logging(level: int = logging.INFO) -> None:
    """표준 출력으로 한 줄 형식의 로그를 내보냅니다. 여러 번 불러도 처리기는 하나입니다."""
    root = logging.getLogger()
    if any(getattr(handler, _HANDLER_MARK, False) for handler in root.handlers):
        return
    handler = logging.StreamHandler(sys.stdout)
    handler.setFormatter(UtcFormatter(LOG_FORMAT))
    handler.addFilter(RequestIdFilter())
    setattr(handler, _HANDLER_MARK, True)
    root.addHandler(handler)
    root.setLevel(level)


class RequestContextMiddleware:
    """요청 ID를 만들고 응답 헤더에 넣습니다. 처리되지 않은 오류를 500으로 바꿉니다."""

    def __init__(self, app: ASGIApp) -> None:
        self.app = app

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return
        request_id = new_request_id()
        token = _request_id.set(request_id)
        state: dict[str, Any] = {"started": False, "status": None}

        async def send_with_request_id(message: Message) -> None:
            if message["type"] == "http.response.start":
                state["started"] = True
                state["status"] = message["status"]
                headers = MutableHeaders(scope=message)
                headers[REQUEST_ID_HEADER] = request_id
            await send(message)

        path = clean(scope.get("path", ""))
        try:
            await self.app(scope, receive, send_with_request_id)
        except Exception as error:
            logger.error(
                "request.failed error=%s path=%s", type(error).__name__, path, exc_info=True
            )
            if state["started"]:
                raise
            response = JSONResponse(
                INTERNAL_ERROR_BODY, status_code=500, headers={REQUEST_ID_HEADER: request_id}
            )
            await response(scope, receive, send)
            state["status"] = 500
        finally:
            # 접근 로그는 메서드, 경로, 상태 코드만 남깁니다(observability-design 2절).
            access_logger.info(
                "http.access method=%s path=%s status=%s",
                clean(scope.get("method", "")),
                path,
                state["status"],
            )
            _request_id.reset(token)
