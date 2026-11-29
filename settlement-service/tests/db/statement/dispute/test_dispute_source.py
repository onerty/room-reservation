"""이의 표에 행 삭제 경로가 없음 (NFR5.7). 소스만 읽고 DB 데이터는 쓰지 않습니다(폴더 공통 픽스처는 DB에 접속합니다)."""

from __future__ import annotations

import re
from pathlib import Path

import settlement.dispute
from settlement.dispute.api import admin_router, host_router

PACKAGE = Path(settlement.dispute.__file__).parent
FORBIDDEN = re.compile(r"\bDELETE\b|\bTRUNCATE\b|session\.delete|\bdelete\(", re.IGNORECASE)


def test_package_has_no_delete_and_routers_have_no_delete_route() -> None:
    sources = sorted(PACKAGE.glob("*.py"))
    assert {path.name for path in sources} >= {
        "models.py",
        "service.py",
        "consistency.py",
        "api.py",
    }
    found = {path.name: FORBIDDEN.findall(path.read_text(encoding="utf-8")) for path in sources}
    assert all(not matches for matches in found.values()), found
    methods = {
        m for router in (admin_router, host_router) for r in router.routes for m in r.methods
    }  # type: ignore[attr-defined]
    assert "DELETE" not in methods


def test_checker_detects_delete() -> None:
    for sample in ('text("DELETE FROM settlement_dispute")', "session.delete(row)", "truncate x"):
        assert FORBIDDEN.search(sample), sample
