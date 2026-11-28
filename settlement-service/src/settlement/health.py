"""상태 확인 `GET /health` (NFR3.8, observability-design 3절).

인증을 걸지 않고 `/api/v1` 밖에 둡니다. 본문에는 상태 값만 담고, 원인은 로그에만 남깁니다.
"""

from __future__ import annotations

import logging

from fastapi import APIRouter, Request
from sqlalchemy import text
from sqlalchemy.engine import Engine
from sqlalchemy.exc import SQLAlchemyError
from starlette.responses import JSONResponse

logger = logging.getLogger("settlement.health")

router = APIRouter()

# 질의 대기 2초(MySQL 옵티마이저 힌트). 연결 대기는 엔진 설정(5초)을 따릅니다.
HEALTH_QUERY = text("SELECT /*+ MAX_EXECUTION_TIME(2000) */ 1")


@router.get("/health")
def health(request: Request) -> JSONResponse:
    engine: Engine = request.app.state.engine
    try:
        with engine.connect() as connection:
            connection.execute(HEALTH_QUERY)
    except SQLAlchemyError as error:
        logger.warning("health.db_unavailable error=%s", type(error).__name__)
        return JSONResponse({"status": "unavailable"}, status_code=503)
    return JSONResponse({"status": "ok"})
