"""공통 인증: 공개 키 적재, 토큰 검증, 요청자 값, 관리자 확인 (security-design 1·2절, BR4.1, BR4.2).

- 정산 서비스는 IdentityAccess를 런타임에 호출하지 않고 공개 키로 검증만 합니다(C4, ADR-005).
- 2~7단계 실패는 모두 401이고 응답 message는 같습니다. 사유는 로그(`auth.rejected reason=`)에만 남깁니다.
- 토큰 원문, `Authorization` 헤더, 서명은 로그에 남기지 않습니다(NFR6.8).
"""

from __future__ import annotations

import logging
import re
import time
from collections.abc import Callable, Mapping
from dataclasses import dataclass
from pathlib import Path
from types import MappingProxyType

import jwt
from cryptography.hazmat.primitives.asymmetric.rsa import RSAPublicKey
from cryptography.hazmat.primitives.serialization import load_pem_public_key
from fastapi import Depends, Request

from settlement.errors import FORBIDDEN, UNAUTHORIZED, ApiError
from settlement.request_context import clean

logger = logging.getLogger("settlement.auth")

ALGORITHM = "RS256"
ISSUER = "yeogi-identity"
MIN_RSA_BITS = 2048
IAT_LEEWAY_SECONDS = (
    30  # exp는 여유 0초, iat는 시계 차이를 감안해 30초(코드 생성 계획 "설계와 다른 점")
)
MAX_SUBJECT_LENGTH = 64
REQUIRED_CLAIMS = ("iss", "sub", "typ", "iat", "exp", "jti")

ADMIN = "ADMIN"
HOST = "HOST"
CUSTOMER = "CUSTOMER"
PRINCIPAL_TYPES = frozenset({CUSTOMER, HOST, ADMIN})

_KID_PATTERN = re.compile(r"[A-Za-z0-9_.-]{1,64}")

UNAUTHORIZED_MESSAGE = "인증이 필요합니다"
FORBIDDEN_MESSAGE = "권한이 없습니다"


class KeyLoadError(Exception):
    """공개 키를 읽지 못했습니다. 서비스 시작을 멈춥니다(NFR6.3)."""


class AuthError(Exception):
    """토큰 검증 실패. `reason`은 로그용 사유 분류입니다."""

    def __init__(self, reason: str) -> None:
        super().__init__(reason)
        self.reason = reason


@dataclass(frozen=True, slots=True)
class Principal:
    """검증된 요청자. U10은 `host_id`로 정산서 귀속을 확인합니다(FR11.3)."""

    subject: str
    principal_type: str
    host_id: int | None


def is_valid_kid(kid: object) -> bool:
    return isinstance(kid, str) and _KID_PATTERN.fullmatch(kid) is not None


def load_public_keys(directory: Path) -> Mapping[str, RSAPublicKey]:
    """`<kid>.pem` 파일을 모두 읽어 kid별 공개 키 표를 만듭니다. 하나라도 틀리거나 0개면 실패합니다."""
    if not directory.is_dir():
        raise KeyLoadError(f"공개 키 디렉터리가 없습니다: {directory}")
    keys: dict[str, RSAPublicKey] = {}
    for path in sorted(directory.glob("*.pem")):
        kid = path.stem
        if not is_valid_kid(kid):
            raise KeyLoadError(f"공개 키 파일 이름(kid) 형식이 틀렸습니다: {path.name}")
        try:
            key = load_pem_public_key(path.read_bytes())
        except (OSError, ValueError, TypeError) as exc:
            raise KeyLoadError(f"공개 키를 읽지 못했습니다: {path.name}") from exc
        if not isinstance(key, RSAPublicKey):
            raise KeyLoadError(f"RSA 공개 키가 아닙니다: {path.name}")
        if key.key_size < MIN_RSA_BITS:
            raise KeyLoadError(f"RSA 키가 {MIN_RSA_BITS}비트보다 짧습니다: {path.name}")
        keys[kid] = key
    if not keys:
        raise KeyLoadError(f"공개 키(*.pem)가 하나도 없습니다: {directory}")
    return MappingProxyType(keys)


class TokenVerifier:
    """시작 시 읽은 공개 키 표로 토큰을 검증합니다. 요청 사이에 바뀌는 상태가 없습니다(NFR1.3)."""

    def __init__(
        self, keys: Mapping[str, RSAPublicKey], *, clock: Callable[[], float] = time.time
    ) -> None:
        self._keys = MappingProxyType(dict(keys))
        self._clock = clock

    @property
    def key_ids(self) -> frozenset[str]:
        return frozenset(self._keys)

    def verify(self, token: str) -> Principal:
        # 2단계: 서명 검증 전에 헤더만 읽어 alg와 kid 형식을 확인합니다.
        try:
            header = jwt.get_unverified_header(token)
        except jwt.InvalidTokenError as exc:
            raise AuthError("bad_header") from exc
        kid = header.get("kid")
        if header.get("alg") != ALGORITHM or not is_valid_kid(kid):
            raise AuthError("bad_header")
        # 3단계: 메모리의 키 표에서만 찾습니다. kid로 파일 경로를 만들지 않습니다.
        key = self._keys.get(kid)
        if key is None:
            raise AuthError("unknown_kid")
        # 4~5단계: RS256 고정, iss, exp(여유 0초), 필수 클레임.
        try:
            claims = jwt.decode(
                token,
                key,
                algorithms=[ALGORITHM],
                issuer=ISSUER,
                leeway=0,
                options={"require": list(REQUIRED_CLAIMS), "verify_iat": False},
            )
        except jwt.ExpiredSignatureError as exc:
            raise AuthError("expired") from exc
        except jwt.InvalidIssuerError as exc:
            raise AuthError("bad_issuer") from exc
        except jwt.MissingRequiredClaimError as exc:
            raise AuthError("missing_claim") from exc
        except jwt.InvalidSignatureError as exc:
            raise AuthError("bad_signature") from exc
        except jwt.InvalidTokenError as exc:
            raise AuthError("bad_claim") from exc
        return self._principal(claims)

    def _principal(self, claims: Mapping[str, object]) -> Principal:
        iat = claims["iat"]
        if not isinstance(iat, int) or isinstance(iat, bool):
            raise AuthError("bad_claim")
        if iat > self._clock() + IAT_LEEWAY_SECONDS:
            raise AuthError("bad_claim")
        subject = claims["sub"]
        if not isinstance(subject, str) or not 1 <= len(subject) <= MAX_SUBJECT_LENGTH:
            raise AuthError("bad_claim")
        jti = claims["jti"]
        if not isinstance(jti, str) or not jti:
            raise AuthError("bad_claim")
        # 6단계: typ 목록. 7단계: HOST이면 hostId가 양의 정수.
        principal_type = claims["typ"]
        if principal_type not in PRINCIPAL_TYPES:
            raise AuthError("bad_typ")
        host_id: int | None = None
        if principal_type == HOST:
            raw_host_id = claims.get("hostId")
            if (
                not isinstance(raw_host_id, int)
                or isinstance(raw_host_id, bool)
                or raw_host_id <= 0
            ):
                raise AuthError("missing_host_id")
            host_id = raw_host_id
        return Principal(subject=subject, principal_type=str(principal_type), host_id=host_id)


def _reject(request: Request, reason: str) -> ApiError:
    logger.warning("auth.rejected reason=%s path=%s", reason, clean(request.url.path))
    return ApiError(401, UNAUTHORIZED, UNAUTHORIZED_MESSAGE)


def get_principal(request: Request) -> Principal:
    """모든 `/api/v1` 경로의 공통 인증 의존성(BR4.2)."""
    header = request.headers.get("Authorization")
    if header is None:
        raise _reject(request, "missing_token")
    scheme, _, token = header.partition(" ")
    if scheme.lower() != "bearer" or not token or token != token.strip() or " " in token:
        raise _reject(request, "bad_header")
    verifier: TokenVerifier = request.app.state.token_verifier
    try:
        return verifier.verify(token)
    except AuthError as error:
        raise _reject(request, error.reason) from None


def require_admin(request: Request, principal: Principal = Depends(get_principal)) -> Principal:  # noqa: B008
    """관리자 전용 경로(BR4.1). typ가 ADMIN이 아니면 403입니다."""
    if principal.principal_type != ADMIN:
        logger.warning("auth.rejected reason=forbidden_typ path=%s", clean(request.url.path))
        raise ApiError(403, FORBIDDEN, FORBIDDEN_MESSAGE)
    return principal


def require_host(request: Request, principal: Principal = Depends(get_principal)) -> Principal:  # noqa: B008
    """호스트 전용 경로(U10 BR7.1). typ가 HOST가 아니면 403입니다. hostId는 토큰 검증에서 이미 필수입니다."""
    if principal.principal_type != HOST or principal.host_id is None:
        logger.warning("auth.rejected reason=forbidden_typ path=%s", clean(request.url.path))
        raise ApiError(403, FORBIDDEN, FORBIDDEN_MESSAGE)
    return principal
