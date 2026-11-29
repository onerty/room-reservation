"""마이그레이션 보존 검사 (NFR5.2, reliability-design 6절).

Alembic 리비전 파일의 `upgrade` 함수에 표·컬럼 삭제, DELETE, TRUNCATE가 있으면 실패합니다.
U1의 check-destructive.sh는 SQL 파일용이라 Python 리비전 파일은 이 테스트로 대신합니다.
"""

from __future__ import annotations

import ast
import re
from pathlib import Path

import pytest

VERSIONS_DIR = Path(__file__).resolve().parents[1] / "migrations" / "versions"
FORBIDDEN = re.compile(r"drop_table|drop_column|\bDELETE\b|\bTRUNCATE\b", re.IGNORECASE)


def destructive_statements(source: str) -> list[str]:
    """`upgrade` 함수 본문에서 금지 구문을 찾습니다."""
    tree = ast.parse(source)
    found: list[str] = []
    for node in ast.walk(tree):
        if isinstance(node, ast.FunctionDef) and node.name == "upgrade":
            body_source = ast.get_source_segment(source, node) or ""
            # docstring과 주석의 설명 문구는 실행되지 않으므로 검사에서 뺍니다.
            docstring = ast.get_docstring(node, clean=False) or ""
            body_source = body_source.replace(docstring, "")
            body_source = "\n".join(line.split("#", 1)[0] for line in body_source.splitlines())
            found.extend(match.group(0) for match in FORBIDDEN.finditer(body_source))
    return found


def revision_files() -> list[Path]:
    return sorted(VERSIONS_DIR.glob("*.py"))


def test_revision_files_exist() -> None:
    assert [path.name for path in revision_files()] == [
        "0001_commission_rate_version.py",
        "0002_source_ingestion.py",
        "0003_settlement_statement.py",
        "0004_settlement_dispute.py",
    ]


@pytest.mark.parametrize("path", revision_files(), ids=lambda path: path.name)
def test_upgrade_has_no_destructive_statement(path: Path) -> None:
    assert destructive_statements(path.read_text(encoding="utf-8")) == []


@pytest.mark.parametrize(
    "statement",
    [
        'op.drop_table("commission_rate_version")',
        'op.drop_column("commission_rate_version", "created_by")',
        'op.execute("DELETE FROM commission_rate_version")',
        'op.execute("truncate table settlement_lock")',
    ],
)
def test_checker_detects_destructive_statement(statement: str) -> None:
    source = f"def upgrade():\n    {statement}\n\n\ndef downgrade():\n    pass\n"
    assert destructive_statements(source) != []


def test_checker_ignores_downgrade() -> None:
    source = 'def upgrade():\n    pass\n\n\ndef downgrade():\n    op.drop_table("x")\n'
    assert destructive_statements(source) == []
