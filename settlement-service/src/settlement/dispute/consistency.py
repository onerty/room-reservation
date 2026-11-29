"""이의 정합성 점검 (NFR4.4, BR3.2, reliability-design 2절).

U10 `statement.consistency`와 별개입니다. U10 자동 점검·반영 작업은 이 함수를 부르지 않습니다.
위반이 없으면 빈 목록을 돌려줍니다.

점검 (2)는 원인 ID가 기존 이의를 가리키는 DISPUTE 조정만 봅니다(NFR4.4 (2)). 이의 행이 없는 DISPUTE 조정
(U10 시험이 `add_adjustment`로 직접 만드는 것 등)은 U11이 만든 것이 아니므로 위반으로 보지 않습니다.
BR3.2의 "DISPUTE 조정마다 승인 이의가 있음"을 NFR4.4가 이렇게 좁혔습니다(NFR 리뷰 1차).
"""

from __future__ import annotations

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from settlement.dispute.models import APPROVED, REJECTED, SUBMITTED, SettlementDispute
from settlement.statement.models import SettlementAdjustment


def _decision_fields_ok(dispute: SettlementDispute) -> bool:
    decided = (dispute.decision_reason, dispute.decided_at, dispute.decided_by)
    adjusted = (dispute.adjustment_amount, dispute.adjustment_id)
    if dispute.status == SUBMITTED:
        return all(value is None for value in (*decided, *adjusted))
    if dispute.status == APPROVED:
        return all(value is not None for value in (*decided, *adjusted)) and (
            dispute.adjustment_amount != 0
        )
    if dispute.status == REJECTED:
        return all(value is not None for value in decided) and all(
            value is None for value in adjusted
        )
    return False


def check_disputes(session: Session) -> list[str]:
    problems: list[str] = []
    disputes = {d.id: d for d in session.scalars(select(SettlementDispute))}
    adjustments: dict[str, list[SettlementAdjustment]] = {}
    for adjustment in session.scalars(
        select(SettlementAdjustment).where(SettlementAdjustment.source_type == "DISPUTE")
    ):
        adjustments.setdefault(adjustment.source_id, []).append(adjustment)

    # (1) 승인 이의마다 (DISPUTE, 이의 ID) 조정이 정확히 하나이고 금액·정산서·조정 ID가 같음
    for dispute in disputes.values():
        if dispute.status != APPROVED:
            continue
        found = adjustments.get(str(dispute.id), [])
        if len(found) != 1:
            problems.append(f"dispute {dispute.id}: DISPUTE 조정 {len(found)}건")
            continue
        adjustment = found[0]
        if (
            adjustment.amount != dispute.adjustment_amount
            or adjustment.statement_id != dispute.statement_id
            or adjustment.id != dispute.adjustment_id
        ):
            problems.append(f"dispute {dispute.id}: 조정 {adjustment.id}와 금액·정산서가 다름")

    # (2) 원인 ID가 기존 이의를 가리키는 DISPUTE 조정은 그 이의가 승인 상태
    for source_id, found in adjustments.items():
        target = (
            disputes.get(int(source_id)) if source_id.isascii() and source_id.isdigit() else None
        )
        if target is not None and target.status != APPROVED:
            for adjustment in found:
                problems.append(
                    f"adjustment {adjustment.id}: 이의 {target.id}가 {target.status}인데 조정이 있음"
                )

    # (3) 정산서당 SUBMITTED 이의는 많아야 하나
    rows = session.execute(
        select(SettlementDispute.statement_id, func.count())
        .where(SettlementDispute.status == SUBMITTED)
        .group_by(SettlementDispute.statement_id)
        .having(func.count() > 1)
    )
    for statement_id, count in rows:
        problems.append(f"statement {statement_id}: 열린 이의 {count}건")

    # (4) 상태별 결정 필드 조합 (DB CHECK와 같은 규칙)
    for dispute in disputes.values():
        if not _decision_fields_ok(dispute):
            problems.append(f"dispute {dispute.id}: {dispute.status} 결정 필드 조합이 틀림")
    return problems
