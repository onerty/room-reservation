"""공통 테스트 픽스처.

- 시험용 RSA 키 쌍은 실행 중에 만들어 임시 디렉터리에 `<kid>.pem`으로 둡니다. 키 파일이나 비밀값이 필요 없습니다.
- `db` 테스트의 DB 픽스처는 `SETTLEMENT_DB_URL`이 없으면 건너뛰지 않고 오류로 실패합니다.
"""

from __future__ import annotations

import os
import time
import uuid
from collections.abc import Callable, Iterator
from pathlib import Path
from typing import Any

import jwt
import pytest
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa

TEST_ISSUER = "yeogi-identity"
PRIMARY_KID = "test-key-1"
SECONDARY_KID = "test-key-2"
DROP = object()
"""`issue_token`에 넘기면 그 클레임을 빼고 발급합니다."""

_DB_DIR = Path(__file__).parent / "db"


def pytest_collection_modifyitems(items: list[pytest.Item]) -> None:
    # tests/db 아래 테스트는 파일에 표시가 없어도 db 마커를 붙입니다.
    for item in items:
        if _DB_DIR in Path(item.path).parents:
            item.add_marker(pytest.mark.db)


def generate_rsa_key(bits: int = 2048) -> rsa.RSAPrivateKey:
    return rsa.generate_private_key(public_exponent=65537, key_size=bits)


def public_pem(key: rsa.RSAPrivateKey) -> bytes:
    return key.public_key().public_bytes(
        serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo
    )


@pytest.fixture(scope="session")
def signing_keys() -> dict[str, rsa.RSAPrivateKey]:
    return {PRIMARY_KID: generate_rsa_key(), SECONDARY_KID: generate_rsa_key()}


@pytest.fixture(scope="session")
def public_key_dir(
    tmp_path_factory: pytest.TempPathFactory, signing_keys: dict[str, rsa.RSAPrivateKey]
) -> Path:
    directory = tmp_path_factory.mktemp("jwt-public-keys")
    for kid, key in signing_keys.items():
        (directory / f"{kid}.pem").write_bytes(public_pem(key))
    return directory


TokenIssuer = Callable[..., str]


@pytest.fixture(scope="session")
def issue_token(signing_keys: dict[str, rsa.RSAPrivateKey]) -> TokenIssuer:
    """시험용 개인 키로 토큰을 발급합니다. 기본은 유효한 ADMIN 토큰입니다.

    클레임은 키워드 인자로 덮어쓰고, `DROP`을 넘기면 뺍니다.
    `headers`로 헤더를 덮어쓸 수 있습니다(예: `{"kid": None}`은 kid 제거).
    """

    def _issue(
        *,
        kid: str | None = PRIMARY_KID,
        key: Any = None,
        algorithm: str = "RS256",
        headers: dict[str, Any] | None = None,
        **claims: Any,
    ) -> str:
        now = int(time.time())
        payload: dict[str, Any] = {
            "iss": TEST_ISSUER,
            "sub": "admin-1",
            "typ": "ADMIN",
            "iat": now,
            "exp": now + 1800,
            "jti": uuid.uuid4().hex,
        }
        for name, value in claims.items():
            if value is DROP:
                payload.pop(name, None)
            else:
                payload[name] = value
        signing_key = key if key is not None else signing_keys[kid or PRIMARY_KID]
        header: dict[str, Any] = {}
        if kid is not None:
            header["kid"] = kid
        if headers:
            header.update(headers)
        header = {name: value for name, value in header.items() if value is not None}
        return jwt.encode(payload, signing_key, algorithm=algorithm, headers=header)

    return _issue


@pytest.fixture(scope="session")
def token_verifier(public_key_dir: Path) -> Any:
    from settlement.auth import TokenVerifier, load_public_keys

    return TokenVerifier(load_public_keys(public_key_dir))


UNREACHABLE_DB_URL = "mysql+pymysql://nobody:nopass@127.0.0.1:1/unreachable"


@pytest.fixture
def app_without_db(token_verifier: Any) -> Iterator[Any]:
    """DB에 닿지 않는 앱. 엔진은 처음 쓸 때 연결하므로, DB를 쓰지 않는 경로만 시험합니다."""
    from settlement.db import create_db_engine
    from settlement.startup import build_app

    engine = create_db_engine(UNREACHABLE_DB_URL)
    yield build_app(engine=engine, token_verifier=token_verifier)
    engine.dispose()


@pytest.fixture
def request_id_logs(caplog: pytest.LogCaptureFixture) -> pytest.LogCaptureFixture:
    """caplog 레코드에도 request_id를 붙입니다(실행 중 처리기와 같은 필터)."""
    from settlement.request_context import RequestIdFilter

    caplog.handler.addFilter(RequestIdFilter())
    caplog.set_level("INFO")
    return caplog


@pytest.fixture(scope="session")
def settlement_db_url() -> str:
    url = os.environ.get("SETTLEMENT_DB_URL", "").strip()
    if not url:
        pytest.fail(
            "db 테스트에는 SETTLEMENT_DB_URL(정산 격리 스키마)이 필요합니다. "
            "./scripts/verify-settlement.sh로 실행하거나 -m 'not db'로 DB 없는 테스트만 실행하세요.",
            pytrace=False,
        )
    return url


@pytest.fixture(scope="session")
def db_engine(settlement_db_url: str) -> Iterator[Any]:
    from settlement.db import create_db_engine

    engine = create_db_engine(settlement_db_url)
    yield engine
    engine.dispose()
