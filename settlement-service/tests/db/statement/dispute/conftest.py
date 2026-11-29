"""U11 DB 시험 픽스처.

- U10 conftest(원천 거래·생성·확정·지급 픽스처, 자동 정합성 점검)를 물려받습니다.
- 모든 시험 끝에 이의 정합성 점검(`check_disputes`)이 비어 있는지 확인합니다(NFR4.4).
  일부러 어긋난 값을 만드는 시험은 `@pytest.mark.allow_inconsistency`를 붙입니다.
"""

from __future__ import annotations

from collections.abc import Callable, Iterator
from typing import Any

import pytest
from sqlalchemy.orm import Session, sessionmaker

from settlement.dispute import consistency, service
from settlement.dispute.models import SettlementDispute
from settlement.statement.aggregate import Actor
from settlement.statement.models import SettlementStatement

ADMIN = Actor("ADMIN", "admin-1")
HOST_ID = 21


@pytest.fixture(autouse=True)
def disputes_consistent(
    request: pytest.FixtureRequest, factory: sessionmaker[Session]
) -> Iterator[None]:
    yield
    if request.node.get_closest_marker("allow_inconsistency"):
        return
    with factory() as session:
        assert consistency.check_disputes(session) == []


@pytest.fixture
def confirmed(
    tx: Any, generate: Callable[..., Any], statement: Callable[..., Any], confirm: Any
) -> Callable[..., SettlementStatement]:
    """10월 거래 하나(10만 원, 수수료 10%)로 확정한 지급 대기 정산서(합계 90,000원)."""

    def _confirmed(amount: int = 100000, *, host_id: int = HOST_ID, accommodation_id: int = 11):
        tx(amount, host_id=host_id, accommodation_id=accommodation_id)
        generate()
        return confirm(statement(accommodation_id=accommodation_id, host_id=host_id))

    return _confirmed


@pytest.fixture
def submit(factory: sessionmaker[Session]) -> Callable[..., SettlementDispute]:
    def _submit(
        statement_id: int, content: str = "환불이 빠졌습니다", host_id: int = HOST_ID
    ) -> SettlementDispute:
        with factory() as session, session.begin():
            return service.submit(session, statement_id, host_id, content)

    return _submit


@pytest.fixture
def decide(factory: sessionmaker[Session]) -> Callable[..., SettlementDispute]:
    def _decide(
        dispute_id: int,
        decision: str = "APPROVE",
        amount: int | None = 5000,
        reason: str = "확인했습니다",
        actor: Actor = ADMIN,
    ) -> SettlementDispute:
        with factory() as session, session.begin():
            return service.decide(
                session, dispute_id, decision=decision, reason=reason, amount=amount, actor=actor
            )

    return _decide


@pytest.fixture
def fresh(factory: sessionmaker[Session]) -> Callable[..., Any]:
    """정산서나 이의를 새로 읽습니다."""

    def _fresh(model: type, row_id: int) -> Any:
        with factory() as session:
            found = session.get(model, row_id)
            assert found is not None
            session.expunge(found)
            return found

    return _fresh
