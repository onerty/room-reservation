"""수수료율 값 객체 (BR1.1~BR1.3, NFR2.1)."""

from __future__ import annotations

import pytest

from settlement.commission_policy.rate import CommissionRate, InvalidCommissionRate


@pytest.mark.parametrize(
    ("text", "basis_points"),
    [
        ("0", 0),
        ("0.00", 0),
        ("0.01", 1),
        ("10.5", 1050),
        ("10.50", 1050),
        ("99.99", 9999),
        ("05", 500),
        ("00.5", 50),
    ],
)
def test_parse_converts_to_basis_points_without_float(text: str, basis_points: int) -> None:
    assert CommissionRate.parse(text).basis_points == basis_points


@pytest.mark.parametrize(
    ("basis_points", "text"), [(1050, "10.50"), (0, "0.00"), (1, "0.01"), (9999, "99.99")]
)
def test_output_always_has_two_decimals(basis_points: int, text: str) -> None:
    assert str(CommissionRate(basis_points)) == text


@pytest.mark.parametrize(
    "text",
    ["100", "100.00", "-1", "10.555", "", " 10", "10 ", "10.", ".5", "1e1", "10\n", "١٠"],
)
def test_parse_rejects_invalid_strings(text: str) -> None:
    with pytest.raises(InvalidCommissionRate):
        CommissionRate.parse(text)


@pytest.mark.parametrize("value", [10.5, 10, True, None, b"10.50"])
def test_parse_rejects_non_string_values(value: object) -> None:
    with pytest.raises(InvalidCommissionRate):
        CommissionRate.parse(value)


@pytest.mark.parametrize("basis_points", [-1, 10000, True])
def test_constructor_enforces_range_invariant(basis_points: int) -> None:
    with pytest.raises(InvalidCommissionRate):
        CommissionRate(basis_points)
