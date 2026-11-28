"""공통 인증 (NFR6.1~NFR6.3, BR4.1, BR4.2, security-design 1·2절). DB 없이 실행합니다."""

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import time
from pathlib import Path
from typing import Any

import pytest
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec
from fastapi.testclient import TestClient

from conftest import DROP, PRIMARY_KID, SECONDARY_KID, generate_rsa_key, public_pem
from settlement.auth import (
    AuthError,
    KeyLoadError,
    Principal,
    TokenVerifier,
    load_public_keys,
)

RATES_PATH = "/api/v1/admin/commission-rates"
UNAUTHORIZED_BODY = {"code": "UNAUTHORIZED", "message": "인증이 필요합니다"}


def _b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def _claims(**overrides: Any) -> dict[str, Any]:
    now = int(time.time())
    claims = {
        "iss": "yeogi-identity",
        "sub": "admin-1",
        "typ": "ADMIN",
        "iat": now,
        "exp": now + 1800,
        "jti": "jti-1",
    }
    claims.update(overrides)
    return claims


def _unsigned_token(header: dict[str, Any], claims: dict[str, Any], signature: bytes) -> str:
    signing_input = f"{_b64(json.dumps(header).encode())}.{_b64(json.dumps(claims).encode())}"
    return f"{signing_input}.{_b64(signature)}"


def _hs256_token(secret: bytes, kid: str) -> str:
    header = {"alg": "HS256", "typ": "JWT", "kid": kid}
    signing_input = f"{_b64(json.dumps(header).encode())}.{_b64(json.dumps(_claims()).encode())}"
    signature = hmac.new(secret, signing_input.encode(), hashlib.sha256).digest()
    return f"{signing_input}.{_b64(signature)}"


def _reason(verifier: TokenVerifier, token: str) -> str:
    with pytest.raises(AuthError) as info:
        verifier.verify(token)
    return info.value.reason


# ---------- 정상 토큰 ----------


def test_valid_admin_token(token_verifier: TokenVerifier, issue_token: Any) -> None:
    assert token_verifier.verify(issue_token()) == Principal("admin-1", "ADMIN", None)


def test_valid_host_token_carries_host_id(token_verifier: TokenVerifier, issue_token: Any) -> None:
    principal = token_verifier.verify(issue_token(sub="host-9", typ="HOST", hostId=9))
    assert principal == Principal("host-9", "HOST", 9)


def test_tokens_signed_with_either_kid_are_accepted(
    token_verifier: TokenVerifier, issue_token: Any
) -> None:
    assert token_verifier.verify(issue_token(kid=PRIMARY_KID)).subject == "admin-1"
    assert token_verifier.verify(issue_token(kid=SECONDARY_KID)).subject == "admin-1"
    assert token_verifier.key_ids == {PRIMARY_KID, SECONDARY_KID}


def test_iat_within_clock_skew_is_accepted(token_verifier: TokenVerifier, issue_token: Any) -> None:
    assert token_verifier.verify(issue_token(iat=int(time.time()) + 25)).subject == "admin-1"


# ---------- 헤더·서명 ----------


def test_alg_none_is_rejected(token_verifier: TokenVerifier) -> None:
    token = _unsigned_token({"alg": "none", "typ": "JWT", "kid": PRIMARY_KID}, _claims(), b"")
    assert _reason(token_verifier, token) == "bad_header"


def test_hs256_signed_with_public_key_is_rejected(
    token_verifier: TokenVerifier, signing_keys: dict[str, Any]
) -> None:
    token = _hs256_token(public_pem(signing_keys[PRIMARY_KID]), PRIMARY_KID)
    assert _reason(token_verifier, token) == "bad_header"


def test_missing_kid_is_rejected(token_verifier: TokenVerifier, issue_token: Any) -> None:
    assert _reason(token_verifier, issue_token(headers={"kid": None})) == "bad_header"


def test_malformed_kid_is_rejected(token_verifier: TokenVerifier, issue_token: Any) -> None:
    token = issue_token(headers={"kid": "../x"})
    assert _reason(token_verifier, token) == "bad_header"


def test_unknown_kid_is_rejected(token_verifier: TokenVerifier, issue_token: Any) -> None:
    assert _reason(token_verifier, issue_token(headers={"kid": "retired-key"})) == "unknown_kid"


def test_signature_from_other_key_is_rejected(
    token_verifier: TokenVerifier, issue_token: Any
) -> None:
    token = issue_token(kid=PRIMARY_KID, key=generate_rsa_key())
    assert _reason(token_verifier, token) == "bad_signature"


def test_garbage_token_is_rejected(token_verifier: TokenVerifier) -> None:
    assert _reason(token_verifier, "not-a-jwt") == "bad_header"


# ---------- 클레임 ----------


def test_token_expired_one_second_ago_is_rejected(
    token_verifier: TokenVerifier, issue_token: Any
) -> None:
    now = int(time.time())
    assert _reason(token_verifier, issue_token(iat=now - 1801, exp=now - 1)) == "expired"


def test_iat_31_seconds_in_future_is_rejected(
    token_verifier: TokenVerifier, issue_token: Any
) -> None:
    assert _reason(token_verifier, issue_token(iat=int(time.time()) + 31)) == "bad_claim"


def test_other_issuer_is_rejected(token_verifier: TokenVerifier, issue_token: Any) -> None:
    assert _reason(token_verifier, issue_token(iss="someone-else")) == "bad_issuer"


@pytest.mark.parametrize("claim", ["sub", "typ", "iat", "exp", "jti"])
def test_missing_required_claim_is_rejected(
    token_verifier: TokenVerifier, issue_token: Any, claim: str
) -> None:
    assert _reason(token_verifier, issue_token(**{claim: DROP})) == "missing_claim"


@pytest.mark.parametrize("subject", ["a" * 65, ""])
def test_subject_length_is_checked(
    token_verifier: TokenVerifier, issue_token: Any, subject: str
) -> None:
    assert _reason(token_verifier, issue_token(sub=subject)) == "bad_claim"


def test_subject_of_64_characters_is_accepted(
    token_verifier: TokenVerifier, issue_token: Any
) -> None:
    assert token_verifier.verify(issue_token(sub="a" * 64)).subject == "a" * 64


def test_typ_outside_list_is_rejected(token_verifier: TokenVerifier, issue_token: Any) -> None:
    assert _reason(token_verifier, issue_token(typ="SUPERUSER")) == "bad_typ"


@pytest.mark.parametrize("host_id", [DROP, 0, -1, "7", True])
def test_host_without_positive_integer_host_id_is_rejected(
    token_verifier: TokenVerifier, issue_token: Any, host_id: Any
) -> None:
    token = issue_token(sub="host-1", typ="HOST", hostId=host_id)
    assert _reason(token_verifier, token) == "missing_host_id"


# ---------- 공개 키 적재 ----------


def test_empty_key_directory_fails(tmp_path: Path) -> None:
    with pytest.raises(KeyLoadError, match="하나도 없습니다"):
        load_public_keys(tmp_path)


def test_missing_key_directory_fails(tmp_path: Path) -> None:
    with pytest.raises(KeyLoadError):
        load_public_keys(tmp_path / "absent")


def test_malformed_key_file_fails(tmp_path: Path, signing_keys: dict[str, Any]) -> None:
    (tmp_path / "good.pem").write_bytes(public_pem(signing_keys[PRIMARY_KID]))
    (tmp_path / "broken.pem").write_text("-----BEGIN PUBLIC KEY-----\nnope\n")
    with pytest.raises(KeyLoadError, match="broken.pem"):
        load_public_keys(tmp_path)


def test_1024_bit_key_fails(tmp_path: Path) -> None:
    (tmp_path / "weak.pem").write_bytes(public_pem(generate_rsa_key(1024)))
    with pytest.raises(KeyLoadError, match="2048"):
        load_public_keys(tmp_path)


def test_non_rsa_key_fails(tmp_path: Path) -> None:
    ec_key = ec.generate_private_key(ec.SECP256R1()).public_key()
    (tmp_path / "ec.pem").write_bytes(
        ec_key.public_bytes(
            serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo
        )
    )
    with pytest.raises(KeyLoadError, match="RSA"):
        load_public_keys(tmp_path)


def test_key_file_name_must_be_valid_kid(tmp_path: Path, signing_keys: dict[str, Any]) -> None:
    (tmp_path / "bad kid.pem").write_bytes(public_pem(signing_keys[PRIMARY_KID]))
    with pytest.raises(KeyLoadError, match="kid"):
        load_public_keys(tmp_path)


# ---------- HTTP 의존성 ----------


def test_missing_token_is_401(app_without_db: Any) -> None:
    response = TestClient(app_without_db).get(RATES_PATH)
    assert response.status_code == 401
    assert response.json() == UNAUTHORIZED_BODY


@pytest.mark.parametrize("header", ["Basic abc", "Bearer", "Bearer ", "Bearer a b", "token"])
def test_malformed_authorization_header_is_401(app_without_db: Any, header: str) -> None:
    response = TestClient(app_without_db).get(RATES_PATH, headers={"Authorization": header})
    assert response.status_code == 401
    assert response.json() == UNAUTHORIZED_BODY


def test_rejections_share_one_message(app_without_db: Any, issue_token: Any) -> None:
    client = TestClient(app_without_db)
    expired = issue_token(exp=int(time.time()) - 1)
    unknown = issue_token(headers={"kid": "retired-key"})
    bodies = [
        client.get(RATES_PATH, headers={"Authorization": f"Bearer {token}"}).json()
        for token in (expired, unknown)
    ]
    assert bodies == [UNAUTHORIZED_BODY, UNAUTHORIZED_BODY]


@pytest.mark.parametrize(("typ", "extra"), [("CUSTOMER", {}), ("HOST", {"hostId": 3})])
def test_non_admin_is_403(
    app_without_db: Any, issue_token: Any, typ: str, extra: dict[str, Any]
) -> None:
    token = issue_token(sub="user-1", typ=typ, **extra)
    response = TestClient(app_without_db).get(
        RATES_PATH, headers={"Authorization": f"Bearer {token}"}
    )
    assert response.status_code == 403
    assert response.json() == {"code": "FORBIDDEN", "message": "권한이 없습니다"}
