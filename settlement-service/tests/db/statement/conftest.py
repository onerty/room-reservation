"""U10 DB 시험 픽스처.

- 원천 거래·원천 환불·격리 사건·귀속 확인은 시험이 정산 스키마에 직접 넣습니다.
  U5·U6 이전이라 시험용 데이터입니다(bolt-plan B6).
- 모든 시험 끝에 정합성 점검(점검 1~6, 확정 정산서 재계산)이 비어 있는지 확인합니다(NFR4.1~NFR4.3).
  일부러 어긋난 값을 만드는 시험은 `@pytest.mark.allow_inconsistency`를 붙입니다.
- 대상 월은 이미 끝난 2025년 달을 씁니다(생성은 끝난 달만 받음).
"""

from __future__ import annotations

import itertools
import uuid
from collections.abc import Callable, Iterator
from dataclasses import replace
from datetime import UTC, date, datetime
from typing import Any

import pytest
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session, sessionmaker

from settlement.commission_policy.models import CommissionRateVersion
from settlement.source_ingestion.models import (
    AttributionReview,
    QuarantinedEvent,
    SourceRefund,
    SourceTransaction,
)
from settlement.statement import consistency, service
from settlement.statement.aggregate import Actor, statement_session_factory
from settlement.statement.generation import GenerationResult, generate_month
from settlement.statement.jobs_lock import statement_job_lock
from settlement.statement.models import SettlementStatement
from settlement.statement.reflection import ReflectionResult, run_reflection
from settlement.statement.settings import StatementSettings

from ..conftest import insert_version

OCT = date(2025, 10, 1)
NOV = date(2025, 11, 1)
DEC = date(2025, 12, 1)
ADMIN = Actor("ADMIN", "admin-1")
_ids = itertools.count(1000)


@pytest.fixture
def factory(session_factory: sessionmaker[Session]) -> sessionmaker[Session]:
    return statement_session_factory(session_factory)


@pytest.fixture(autouse=True)
def consistent(request: pytest.FixtureRequest, factory: sessionmaker[Session]) -> Iterator[None]:
    yield
    if request.node.get_closest_marker("allow_inconsistency"):
        return
    with factory() as session:
        assert consistency.check_statements(session) == []
        assert consistency.recompute_confirmed(session) == []
        assert consistency.integrity_violations(session) == []


@pytest.fixture
def rate(session_factory: sessionmaker[Session]) -> CommissionRateVersion:
    """2020-01-01부터 10.00%."""
    when = datetime(2020, 1, 1, tzinfo=UTC)
    with session_factory() as session:
        return insert_version(session, basis_points=1000, effective_from=when, created_at=when)


Tx = Callable[..., SourceTransaction]


@pytest.fixture
def tx(session_factory: sessionmaker[Session], rate: CommissionRateVersion) -> Tx:
    def _tx(
        amount: int = 100000,
        *,
        accommodation_id: int = 11,
        host_id: int = 21,
        check_out: date = date(2025, 10, 10),
        basis_points: int | None = None,
        backfilled: int = 0,
        origin: str = "EVENT",
    ) -> SourceTransaction:
        n = next(_ids)
        row = SourceTransaction(
            payment_id=n,
            reservation_id=n,
            accommodation_id=accommodation_id,
            host_id=host_id,
            check_out_date=check_out,
            amount=amount,
            paid_at=datetime(2025, 9, 1, tzinfo=UTC),
            commission_rate_version_id=rate.id,
            commission_rate_basis_points=rate.rate_basis_points
            if basis_points is None
            else basis_points,
            backfilled_refund_amount=backfilled,
            origin=origin,
            source_event_id=str(uuid.uuid4()),
            created_at=datetime.now(UTC),
        )
        with session_factory() as session:
            session.add(row)
            session.commit()
        return row

    return _tx


Refund = Callable[..., SourceRefund]


@pytest.fixture
def refund(session_factory: sessionmaker[Session]) -> Refund:
    def _refund(
        transaction: SourceTransaction, amount: int, *, canceled_at: datetime | None = None
    ) -> SourceRefund:
        n = next(_ids)
        row = SourceRefund(
            refund_id=n,
            source_transaction_id=transaction.id,
            payment_id=transaction.payment_id,
            reservation_id=transaction.reservation_id,
            refund_amount=amount,
            canceled_at=canceled_at or datetime(2025, 10, 20, tzinfo=UTC),
            cancel_type="CUSTOMER_CANCEL",
            source_event_id=str(uuid.uuid4()),
            created_at=datetime.now(UTC),
        )
        with session_factory() as session:
            session.add(row)
            session.commit()
        return row

    return _refund


@pytest.fixture
def settings() -> StatementSettings:
    return StatementSettings()


@pytest.fixture
def generate(db_engine: Engine, factory: sessionmaker[Session]) -> Callable[..., GenerationResult]:
    def _generate(month: date = OCT, actor: Actor = ADMIN) -> GenerationResult:
        with statement_job_lock(db_engine) as lock:
            return generate_month(factory, lock, month, actor)

    return _generate


@pytest.fixture
def reflect(
    db_engine: Engine, factory: sessionmaker[Session], settings: StatementSettings
) -> Callable[..., ReflectionResult]:
    def _reflect(**overrides: Any) -> ReflectionResult:
        with statement_job_lock(db_engine) as lock:
            return run_reflection(factory, lock, replace(settings, **overrides))

    return _reflect


@pytest.fixture
def statement(factory: sessionmaker[Session]) -> Callable[..., SettlementStatement]:
    def _statement(
        accommodation_id: int = 11, host_id: int = 21, month: date = OCT
    ) -> SettlementStatement:
        with factory() as session:
            found = (
                session.query(SettlementStatement)
                .filter_by(accommodation_id=accommodation_id, host_id=host_id, target_month=month)
                .one()
            )
            session.expunge(found)
            return found

    return _statement


@pytest.fixture
def confirm(factory: sessionmaker[Session]) -> Callable[..., SettlementStatement]:
    def _confirm(stmt: SettlementStatement, reason: str | None = None) -> SettlementStatement:
        with factory() as session, session.begin():
            fresh = session.get(SettlementStatement, stmt.id)
            assert fresh is not None
            return service.confirm(
                session,
                stmt.id,
                expected_version=fresh.version,
                actor=ADMIN,
                override_reason=reason,
                ingestion=None,
            )

    return _confirm


@pytest.fixture
def pay(factory: sessionmaker[Session]) -> Callable[..., Any]:
    def _pay(stmt: SettlementStatement, record_type: str = "PAID") -> Any:
        with factory() as session, session.begin():
            fresh = session.get(SettlementStatement, stmt.id)
            assert fresh is not None
            return service.record_payout(
                session,
                stmt.id,
                expected_version=fresh.version,
                record_type=record_type,
                memo=None,
                actor=ADMIN,
            )

    return _pay


@pytest.fixture
def quarantine(session_factory: sessionmaker[Session]) -> Callable[..., QuarantinedEvent]:
    def _quarantine(
        payload: dict[str, Any], reservation_id: int | None = None, kind: str = "MALFORMED"
    ) -> QuarantinedEvent:
        row = QuarantinedEvent(
            event_id=str(uuid.uuid4()),
            sequence=next(_ids),
            event_type="PAYMENT_COMPLETED",
            reservation_id=reservation_id,
            kind=kind,
            reason_code="INVALID_FIELD",
            payload=payload,
            status="OPEN",
            created_at=datetime.now(UTC),
        )
        with session_factory() as session:
            session.add(row)
            session.commit()
        return row

    return _quarantine


@pytest.fixture
def review(session_factory: sessionmaker[Session]) -> Callable[..., AttributionReview]:
    def _review(accommodation_id: int | None) -> AttributionReview:
        n = next(_ids)
        row = AttributionReview(
            reservation_id=n,
            event_id=str(uuid.uuid4()),
            check_out_date=date(2025, 10, 10),
            issues="MISSING_HOST_LINK",
            proposed={
                "attribution": {"status": "NEEDS_REVIEW", "accommodationId": accommodation_id}
            },
            status="OPEN",
            created_at=datetime.now(UTC),
        )
        with session_factory() as session:
            session.add(row)
            session.commit()
        return row

    return _review
