"""Java(U3)가 발급한 토큰을 정산 서비스 검증기(U8)가 검증하는지 확인합니다(이슈 #4 완료 조건, U3 cicd-pipeline 3절).

`scripts/verify-settlement.sh`가 Java 테스트 `IdentityTokenFixtureTest`를 먼저 실행해 토큰과 공개 키를 만들고,
`IDENTITY_TOKEN_FIXTURE_DIR`로 경로를 넘깁니다. 변수가 없으면 건너뛰지 않고 실패합니다.
"""

from __future__ import annotations

import os
from pathlib import Path

import pytest

from settlement.auth import AuthError, Principal, TokenVerifier, load_public_keys

pytestmark = pytest.mark.db

HOST_ID = 7


@pytest.fixture(scope="module")
def fixture_dir() -> Path:
    value = os.environ.get("IDENTITY_TOKEN_FIXTURE_DIR", "").strip()
    if not value:
        pytest.fail(
            "IDENTITY_TOKEN_FIXTURE_DIR가 없습니다. ./scripts/verify-settlement.sh로 실행하세요.",
            pytrace=False,
        )
    path = Path(value)
    assert (path / "host.jwt").is_file(), "Java 고정 파일(host.jwt)이 없습니다"
    return path


@pytest.fixture(scope="module")
def java_verifier(fixture_dir: Path) -> TokenVerifier:
    return TokenVerifier(load_public_keys(fixture_dir / "public"))


def _token(fixture_dir: Path, name: str) -> str:
    return (fixture_dir / name).read_text().strip()


def test_host_token_from_java_is_accepted_with_host_id(
    java_verifier: TokenVerifier, fixture_dir: Path
) -> None:
    principal = java_verifier.verify(_token(fixture_dir, "host.jwt"))
    assert principal == Principal("12", "HOST", HOST_ID)


def test_customer_token_from_java_is_accepted_as_customer(
    java_verifier: TokenVerifier, fixture_dir: Path
) -> None:
    assert java_verifier.verify(_token(fixture_dir, "customer.jwt")) == Principal(
        "42", "CUSTOMER", None
    )


def test_refresh_token_from_java_is_rejected(
    java_verifier: TokenVerifier, fixture_dir: Path
) -> None:
    with pytest.raises(AuthError) as info:
        java_verifier.verify(_token(fixture_dir, "refresh.jwt"))
    assert info.value.reason == "bad_typ"
