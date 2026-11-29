"""초기 반영 끝단 간 시험은 `scripts/e2e/run-e2e.sh`의 2단계가 환경 변수를 주고 실행합니다(U7 cicd-pipeline 2절).

`tests/e2e/conftest.py`와 같이, 환경 변수 없이 모이면 오류 대신 건너뜀으로 표시합니다. 2단계는 건너뜀 0건을 확인합니다.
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
