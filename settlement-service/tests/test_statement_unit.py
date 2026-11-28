"""U10 단위 시험: 금액 계산, KST 월, 설정, 소스 검사 (BR2, BR3.5, BR9.1, NFR2.2, NFR5.4)."""

from __future__ import annotations

import re
from datetime import UTC, date, datetime
from pathlib import Path

import pytest

from settlement.config import ConfigError
from settlement.statement import calculation, months
from settlement.statement.settings import load_statement_settings

PACKAGE = Path(__file__).resolve().parents[1] / "src" / "settlement" / "statement"

# ---------- 금액 (FR15, NFR2.2) ----------


def test_fr15_example_at_10_5_percent() -> None:
    rows = [(100000, 0), (33333, 0), (50000, 50000)]
    commissions = [calculation.commission(paid, refunded, 1050) for paid, refunded in rows]
    payouts = [calculation.payout(paid, refunded, 1050) for paid, refunded in rows]
    assert commissions == [10500, 3499, 0]
    assert payouts == [89500, 29834, 0]
    assert (sum(p for p, _ in rows), sum(r for _, r in rows), sum(commissions), sum(payouts)) == (
        183333,
        50000,
        13999,
        119334,
    )


@pytest.mark.parametrize(
    ("paid", "refunded", "bp", "commission", "payout"),
    [
        (0, 0, 1000, 0, 0),
        (1, 0, 9999, 0, 1),
        (1, 0, 0, 0, 1),
        (100000, 0, 0, 0, 100000),
        (100000, 0, 9999, 99990, 10),
        (2**31 - 1, 0, 1000, 214748364, 1932735283),
        (100000, 30000, 1000, 7000, 63000),
        (100000, 50000, 1000, 5000, 45000),
    ],
)
def test_boundaries(paid: int, refunded: int, bp: int, commission: int, payout: int) -> None:
    assert calculation.commission(paid, refunded, bp) == commission
    assert calculation.payout(paid, refunded, bp) == payout


@pytest.mark.parametrize("args", [(100, 101, 1000), (100, 0, 10000), (100, 0, -1)])
def test_invalid_inputs_are_rejected(args: tuple[int, int, int]) -> None:
    with pytest.raises(ValueError):
        calculation.commission(*args)


def test_float_is_rejected() -> None:
    with pytest.raises(TypeError):
        calculation.commission(100.0, 0, 1000)  # type: ignore[arg-type]


def test_status_by_sign() -> None:
    assert calculation.status_for(1) == "PAYOUT_PENDING"
    assert calculation.status_for(-1) == "RECOVERY_PENDING"
    assert calculation.status_for(0) == "NO_ACTION_REQUIRED"
    assert calculation.status_for(2**40) == "PAYOUT_PENDING"


def test_rate_text() -> None:
    assert [calculation.rate_text(bp) for bp in (1050, 1000, 0, 9999, 5)] == [
        "10.50",
        "10.00",
        "0.00",
        "99.99",
        "0.05",
    ]


def test_calculation_has_no_float_or_decimal() -> None:
    import ast

    tree = ast.parse((PACKAGE / "calculation.py").read_text(encoding="utf-8"))
    bad = [
        node
        for node in ast.walk(tree)
        if (isinstance(node, ast.Constant) and isinstance(node.value, float))
        or (isinstance(node, ast.BinOp) and isinstance(node.op, ast.Div))
        or (isinstance(node, ast.Name) and node.id in ("float", "Decimal", "round"))
    ]
    assert bad == []


# ---------- KST 월 (BR3.5, BR9.1, ADR-015) ----------


def test_payout_due_date_is_10th_of_next_month() -> None:
    assert months.payout_due_date(date(2025, 10, 1)) == date(2025, 11, 10)
    assert months.payout_due_date(date(2025, 12, 1)) == date(2026, 1, 10)


def test_kst_month_boundary() -> None:
    assert months.kst_date(datetime(2025, 10, 31, 14, 59, 59, tzinfo=UTC)) == date(2025, 10, 31)
    assert months.kst_date(datetime(2025, 10, 31, 15, 0, 0, tzinfo=UTC)) == date(2025, 11, 1)
    since, until = months.kst_month_utc_range(date(2025, 11, 1))
    assert (since, until) == (
        datetime(2025, 10, 31, 15, tzinfo=UTC),
        datetime(2025, 11, 30, 15, tzinfo=UTC),
    )


def test_completed_month_uses_kst() -> None:
    assert not months.is_completed(date(2025, 10, 1), datetime(2025, 10, 31, 14, 59, tzinfo=UTC))
    assert months.is_completed(date(2025, 10, 1), datetime(2025, 10, 31, 15, 0, tzinfo=UTC))


def test_overdue_boundary_is_kst_midnight_of_due_date() -> None:
    due = date(2025, 11, 10)
    assert not months.is_overdue(due, datetime(2025, 11, 9, 14, 59, 59, tzinfo=UTC))
    assert months.is_overdue(due, datetime(2025, 11, 9, 15, 0, 0, tzinfo=UTC))


@pytest.mark.parametrize(
    "text", ["2025-1", "2025-13", "25-10", "2025/10", "1999-12", "2025-00", ""]
)
def test_parse_month_rejects_bad_text(text: str) -> None:
    with pytest.raises(ValueError):
        months.parse_month(text)


def test_months_between() -> None:
    assert months.months_between(date(2025, 11, 5), date(2026, 1, 1)) == [
        date(2025, 11, 1),
        date(2025, 12, 1),
        date(2026, 1, 1),
    ]
    assert months.operation_start_month(datetime(2025, 11, 30, 15, tzinfo=UTC)) == date(2025, 12, 1)


# ---------- 설정 (infrastructure-specification 2절) ----------


def test_settings_defaults_and_values() -> None:
    assert load_statement_settings({}).enabled is False
    assert load_statement_settings({}).interval_seconds == 300
    loaded = load_statement_settings(
        {
            "SETTLEMENT_STATEMENT_JOBS_ENABLED": "YES",
            "SETTLEMENT_STATEMENT_JOBS_INTERVAL_SECONDS": "60",
            "SETTLEMENT_OPERATION_STARTED_AT": "2025-12-01T00:00:00+09:00",
        }
    )
    assert (loaded.enabled, loaded.interval_seconds) == (True, 60)
    assert loaded.operation_started_at == datetime(2025, 11, 30, 15, tzinfo=UTC)


@pytest.mark.parametrize(
    ("name", "value"),
    [
        ("SETTLEMENT_STATEMENT_JOBS_ENABLED", "maybe"),
        ("SETTLEMENT_STATEMENT_JOBS_INTERVAL_SECONDS", "59"),
        ("SETTLEMENT_STATEMENT_JOBS_INTERVAL_SECONDS", "3601"),
        ("SETTLEMENT_STATEMENT_JOBS_INTERVAL_SECONDS", "5m"),
        ("SETTLEMENT_OPERATION_STARTED_AT", "2025-12-01T00:00:00"),
        ("SETTLEMENT_OPERATION_STARTED_AT", "내일"),
    ],
)
def test_invalid_settings(name: str, value: str) -> None:
    with pytest.raises(ConfigError):
        load_statement_settings({name: value})


# ---------- 삭제 경로 없음 (NFR5.4) ----------


def test_statement_package_has_no_delete_path() -> None:
    pattern = re.compile(
        r"\bDELETE\b|\.delete\(|session\.delete|TRUNCATE|DROP\s+TABLE", re.IGNORECASE
    )
    hits = [
        f"{path.name}:{number}"
        for path in sorted(PACKAGE.glob("*.py"))
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1)
        if pattern.search(line)
    ]
    assert hits == []
    from settlement.statement.api import admin_router, host_router

    methods = {
        method
        for router in (admin_router, host_router)
        for route in router.routes
        for method in route.methods
    }  # type: ignore[attr-defined]
    assert "DELETE" not in methods
    assert "PUT" not in methods
