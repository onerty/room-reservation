"""수수료율 정책 업무 로직 (WF1~WF3, BR2.1~BR3.2, NFR3.1, NFR3.4).

- 등록은 호출한 쪽의 트랜잭션 안에서 처리하고, 커밋은 호출한 쪽(요청 단위 세션)이 합니다.
- `effective_rate_at`은 호출한 쪽(U9)의 세션으로 읽기만 하며 트랜잭션을 열거나 커밋하지 않습니다.
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import UTC, datetime

from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from settlement.commission_policy.models import EFFECTIVE_FROM_UNIQUE, CommissionRateVersion
from settlement.commission_policy.rate import CommissionRate
from settlement.commission_policy.repository import CommissionRateRepository
from settlement.db import acquire_lock, db_utc_now

REGISTRATION_LOCK = "commission_rate_registration"
ALREADY_EFFECTIVE = "COMMISSION_RATE_ALREADY_EFFECTIVE"
DUPLICATE_EFFECTIVE_FROM = "COMMISSION_RATE_DUPLICATE_EFFECTIVE_FROM"

_MYSQL_DUPLICATE_ENTRY = 1062


@dataclass(frozen=True, slots=True)
class RateVersion:
    """다른 모듈(U9)에 돌려주는 읽기 전용 조회 결과(C9)."""

    version_id: int
    rate: CommissionRate
    effective_from: datetime


class RegistrationConflict(Exception):
    """등록 규칙 위반(409). `code`는 계약 C7의 오류 코드입니다."""

    def __init__(self, code: str) -> None:
        super().__init__(code)
        self.code = code


class NoEffectiveRate(LookupError):
    """시각 at에 유효한 버전이 없습니다(BR3.2). DB 오류와 다른 업무 오류입니다."""

    def __init__(self, at: datetime) -> None:
        super().__init__(f"유효한 수수료율 버전이 없습니다: {at.isoformat()}")
        self.at = at


def _require_aware(value: datetime, name: str) -> None:
    if not isinstance(value, datetime) or value.tzinfo is None or value.utcoffset() is None:
        raise ValueError(f"{name}은 시간대가 있는 datetime이어야 합니다")


def _is_duplicate_effective_from(error: IntegrityError) -> bool:
    args = getattr(error.orig, "args", ())
    return (
        bool(args)
        and args[0] == _MYSQL_DUPLICATE_ENTRY
        and EFFECTIVE_FROM_UNIQUE in str(error.orig)
    )


def register_rate_version(
    session: Session, *, rate: CommissionRate, effective_from: datetime, created_by: str
) -> CommissionRateVersion:
    """새 버전을 추가합니다. 위반이면 `RegistrationConflict`입니다.

    잠금 행 읽기를 트랜잭션의 첫 질의로 두어, 개수·중복 검사가 앞선 등록의 커밋 결과를 보게 합니다
    (REPEATABLE READ 스냅샷이 잠금 뒤에 만들어짐).
    """
    _require_aware(effective_from, "effective_from")
    acquire_lock(session, REGISTRATION_LOCK)  # BR2.5: 다른 등록은 여기서 기다립니다.
    now = db_utc_now(session)  # 기준 시계는 DB 서버의 UTC 시각(reliability-design 2절)
    repository = CommissionRateRepository(session)
    has_versions = repository.count() > 0
    if has_versions and effective_from <= now:  # BR2.2 (첫 버전은 BR2.3으로 예외)
        raise RegistrationConflict(ALREADY_EFFECTIVE)
    if repository.exists_at(effective_from):  # BR2.4
        raise RegistrationConflict(DUPLICATE_EFFECTIVE_FROM)
    version = CommissionRateVersion(
        rate_basis_points=rate.basis_points,
        effective_from=effective_from.astimezone(UTC),
        created_by=created_by,
        created_at=now,
    )
    try:
        return repository.add(version)
    except IntegrityError as error:
        # 잠금을 거치지 않은 쓰기와 겹친 경우에도 유일 제약이 막습니다. 세션 롤백은 호출한 쪽이 합니다.
        if _is_duplicate_effective_from(error):
            raise RegistrationConflict(DUPLICATE_EFFECTIVE_FROM) from error
        raise


def list_rate_versions(session: Session) -> list[CommissionRateVersion]:
    """모든 버전을 적용 시작 시각 내림차순으로 돌려줍니다(WF2)."""
    return CommissionRateRepository(session).list_all()


def effective_rate_at(session: Session, at: datetime) -> RateVersion:
    """시각 at의 유효 수수료율(C9). effectiveFrom <= at 중 가장 늦은 버전입니다(BR3.1).

    시간대 없는 at은 호출 오류(`ValueError`), 버전이 없으면 `NoEffectiveRate`,
    DB 오류는 감추지 않고 그대로 올립니다(NFR3.4).
    """
    _require_aware(at, "at")
    found = CommissionRateRepository(session).find_effective_at(at.astimezone(UTC))
    if found is None:
        raise NoEffectiveRate(at)
    return RateVersion(
        version_id=found.id,
        rate=CommissionRate(found.rate_basis_points),
        effective_from=found.effective_from,
    )
