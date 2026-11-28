"""끝단 간 시험은 `scripts/e2e/run-e2e.sh`가 SETTLEMENT_E2E_DIR을 주고 실행합니다.

명령줄의 `-m`이 `addopts`의 `-m 'not e2e'`를 덮어써 이 시험이 잘못 모이면, 오류 대신 건너뜀으로 표시합니다.
검증 단계 3은 건너뜀 0건을 확인하므로 이 건너뜀이 통과로 처리되지 않습니다.
"""

from __future__ import annotations

import os

import pytest


def pytest_collection_modifyitems(items: list[pytest.Item]) -> None:
    if os.environ.get("SETTLEMENT_E2E_DIR"):
        return
    skip = pytest.mark.skip(reason="SETTLEMENT_E2E_DIR 없음: scripts/e2e/run-e2e.sh로 실행합니다")
    for item in items:
        if "e2e" in item.keywords:
            item.add_marker(skip)
