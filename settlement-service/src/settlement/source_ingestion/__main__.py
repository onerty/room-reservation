"""명령줄 한 번 실행: `python -m settlement.source_ingestion` (테스트·끝단 간 단계용).

설정은 정산 서비스와 같은 환경 변수(`SETTLEMENT_DB_URL`, `SETTLEMENT_SOURCE_SCHEMA` 등)에서 읽습니다.
결과 한 줄을 출력하고, 실패하면 종료 코드 1입니다.
"""

from __future__ import annotations

import sys

from settlement.config import ConfigError, load_settings
from settlement.db import create_db_engine, create_session_factory
from settlement.request_context import configure_logging
from settlement.source_ingestion.ingest import run_once
from settlement.source_ingestion.settings import load_ingestion_settings
from settlement.source_ingestion.source import install_source_guard


def main() -> int:
    configure_logging()
    try:
        settings = load_settings()
        ingestion = load_ingestion_settings()
    except ConfigError as error:
        print(f"설정 오류: {error}", file=sys.stderr)
        return 2
    if ingestion is None:
        print("SETTLEMENT_SOURCE_SCHEMA가 필요합니다", file=sys.stderr)
        return 2
    engine = create_db_engine(settings.db_url)
    install_source_guard(engine, ingestion.source_schema)
    try:
        result = run_once(create_session_factory(engine), ingestion)
    except Exception:
        return 1
    finally:
        engine.dispose()
    print(
        f"committed={result.committed} scanned={result.scanned} applied={result.applied} skipped={result.skipped}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
