"""공통 오류 형식 `{code, message}` (BR4.3, NFR6.7, security-design 4절).

- 프레임워크 기본 검증 오류(422)는 400 `VALIDATION_ERROR`로 바꿉니다.
- 500 응답에는 내부 정보(스택, SQL)를 넣지 않습니다. 처리되지 않은 오류는 요청 문맥 미들웨어가 다룹니다.
"""

from __future__ import annotations

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from starlette.exceptions import HTTPException as StarletteHTTPException
from starlette.responses import JSONResponse

VALIDATION_ERROR = "VALIDATION_ERROR"
UNAUTHORIZED = "UNAUTHORIZED"
FORBIDDEN = "FORBIDDEN"
NOT_FOUND = "NOT_FOUND"
METHOD_NOT_ALLOWED = "METHOD_NOT_ALLOWED"
INTERNAL_ERROR = "INTERNAL_ERROR"

VALIDATION_MESSAGE = "요청 형식이 올바르지 않습니다"

_HTTP_CODES: dict[int, tuple[str, str]] = {
    400: (VALIDATION_ERROR, VALIDATION_MESSAGE),
    401: (UNAUTHORIZED, "인증이 필요합니다"),
    403: (FORBIDDEN, "권한이 없습니다"),
    404: (NOT_FOUND, "찾을 수 없습니다"),
    405: (METHOD_NOT_ALLOWED, "허용되지 않은 메서드입니다"),
}


class ApiError(Exception):
    """경로 처리에서 정해진 오류 응답을 돌려줄 때 씁니다."""

    def __init__(self, status_code: int, code: str, message: str) -> None:
        super().__init__(code)
        self.status_code = status_code
        self.code = code
        self.message = message


def error_body(code: str, message: str) -> dict[str, str]:
    return {"code": code, "message": message}


async def _api_error(_request: Request, error: Exception) -> JSONResponse:
    if not isinstance(error, ApiError):  # 처리기 등록 타입으로 보장되지만 그대로 올립니다.
        raise error
    return JSONResponse(error_body(error.code, error.message), status_code=error.status_code)


async def _validation_error(_request: Request, _error: Exception) -> JSONResponse:
    # 어느 필드가 왜 틀렸는지(입력값 포함)는 응답에 넣지 않습니다.
    return JSONResponse(error_body(VALIDATION_ERROR, VALIDATION_MESSAGE), status_code=400)


async def _http_error(_request: Request, error: Exception) -> JSONResponse:
    if not isinstance(error, StarletteHTTPException):
        raise error
    code, message = _HTTP_CODES.get(
        error.status_code, (INTERNAL_ERROR, "요청을 처리하지 못했습니다")
    )
    return JSONResponse(
        error_body(code, message), status_code=error.status_code, headers=error.headers
    )


def install_error_handlers(app: FastAPI) -> None:
    app.add_exception_handler(ApiError, _api_error)
    app.add_exception_handler(RequestValidationError, _validation_error)
    app.add_exception_handler(StarletteHTTPException, _http_error)
