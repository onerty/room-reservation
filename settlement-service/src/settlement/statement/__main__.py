"""명령줄 실행 (infrastructure-specification 3절).

`python -m settlement.statement generate --month YYYY-MM` 또는 `python -m settlement.statement reflect`
"""

from __future__ import annotations

import argparse
import sys

from settlement.config import ConfigError, load_settings
from settlement.db import create_db_engine, create_session_factory, db_utc_now
from settlement.request_context import configure_logging
from settlement.statement import months
from settlement.statement.aggregate import statement_session_factory
from settlement.statement.generation import InvalidTargetMonth, check_target_month, generate_month
from settlement.statement.jobs_lock import JobsBusy, statement_job_lock
from settlement.statement.reflection import run_reflection
from settlement.statement.settings import load_statement_settings


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="python -m settlement.statement")
    commands = parser.add_subparsers(dest="command", required=True)
    generate = commands.add_parser("generate")
    generate.add_argument("--month", required=True)
    commands.add_parser("reflect")
    args = parser.parse_args(argv)
    configure_logging()
    try:
        settings = load_settings()
        statement_settings = load_statement_settings()
        target = months.parse_month(args.month) if args.command == "generate" else None
    except (ConfigError, ValueError) as error:
        print(f"설정 오류: {error}", file=sys.stderr)
        return 2
    engine = create_db_engine(settings.db_url)
    factory = statement_session_factory(create_session_factory(engine))
    try:
        if target is not None:
            with factory() as session:
                target = check_target_month(target, db_utc_now(session), statement_settings)
        with statement_job_lock(engine) as lock:
            if target is not None:
                result = generate_month(factory, lock, target)
                print(
                    f"created={result.created} refreshed={result.refreshed} failed={result.failed}"
                )
                return 0 if result.completed else 1
            reflection = run_reflection(factory, lock, statement_settings)
            print(
                f"refunds={reflection.refund_adjustments} late={reflection.late_adjustments} failed={reflection.failed}"
            )
            return 0 if reflection.failed == 0 else 1
    except InvalidTargetMonth as error:
        print(f"대상 월 오류: {error}", file=sys.stderr)
        return 2
    except JobsBusy:
        print("정산서 작업이 실행 중입니다", file=sys.stderr)
        return 3
    finally:
        engine.dispose()


if __name__ == "__main__":
    raise SystemExit(main())
