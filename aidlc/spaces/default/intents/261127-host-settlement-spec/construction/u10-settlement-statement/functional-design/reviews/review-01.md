## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/functional-design/rules.md > BR5.2 logic ("직전 반영 지급액"), entities.md > SettlementAdjustment indexes, CarryoverAdjustment | 직전 반영 지급액을 "항목 payoutAmount(또는 늦은 거래 조정의 recalculatedPayoutAmount) + 그 거래의 이전 환불 조정 합"으로 정의하는데, 이전 환불 조정이 아직 이월 대기(carryover_adjustment, PENDING)에 있으면 이 합에 들어가는지 적혀 있지 않습니다. 이월 대기 표에는 sourceTransactionId 인덱스도 없고, SettlementAdjustment의 sourceTransactionId 인덱스만 BR5.2용으로 지정돼 있습니다. 실패 시나리오는 이렇습니다. 결제 100,000원·10%로 10월 정산서가 PAID이고 11월 정산서가 아직 없을 때 30,000원 환불이 들어오면 −27,000이 PENDING으로 저장됩니다. 이어서 20,000원 환불이 오면 직전 지급액을 90,000(조정 표만 합산)으로 읽어 재계산 45,000 − 90,000 = −45,000이 됩니다. 정답은 −18,000이고 합계는 −45,000이어야 하는데 −72,000이 되어 호스트에게 27,000원을 더 회수합니다. FR18.3과 NFR4에 직접 영향을 주는 금전 오류입니다. | BR5.2에 "직전 반영 지급액 = 기준 지급액 + 같은 sourceTransactionId의 모든 환불 조정 합(settlement_adjustment와 PENDING·APPLIED 이월 대기 조정 모두, APPLIED는 이미 조정 표에 있으므로 중복 합산하지 않음)"을 명시하세요. carryover_adjustment에 sourceTransactionId 인덱스를 추가하세요. 구현을 단순하게 하려면 "그 거래의 가장 최근 조정의 recalculatedPayoutAmount"를 기준으로 삼는 방법도 있습니다. 위 시나리오(−27,000 대기 후 −18,000)와 이월 대기 중 늦은 거래 조정 뒤 환불 시나리오를 시험으로 넣으세요. | New |
| R-02 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/functional-design/functional-spec.md > 3.3 단계 2·3, rules.md > BR5.4·BR6.5 | 환불·늦은 거래의 붙일 곳을 정하는 원인 정산서 상태를 잠금 전에 읽습니다(3.3 단계 2). 단계 3은 "붙일 정산서 행을 잠근 트랜잭션"이라고만 하고, 원인 정산서의 상태를 잠근 뒤 다시 읽는다는 말이 없습니다. 3.4는 이를 전제로 쓰였지만 3.3과 BR5.4에는 없어서, 구현이 처리 전으로 읽은 원인 정산서에 지급 완료가 먼저 커밋된 뒤 조정을 붙이면 PAID 정산서가 바뀝니다(FR19.5 위반). | 3.3 단계 3과 BR5.4에 "원인 정산서 행을 잠근 뒤 상태를 다시 읽고 BR5.4 위치를 그때 정한다"를 명시하고, 지급 기록과 환불 조정을 동시에 보내는 시험(예시 '동시성')에 두 순서를 모두 넣으세요. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/functional-design/rules.md > BR1.4, BR5.5 logic (2) | "정산 항목도 늦은 거래 조정도 없는 대상 거래"라고만 써서 이월 대기 중인 늦은 거래 조정을 제외하는지 모호합니다. functional-spec.md 3.3 단계 1은 "이월 대기 포함"이라 서로 다릅니다. 이월 대기 표와 조정 표 사이에는 유일 제약이 없어, BR5.5만 따르면 같은 거래의 늦은 거래 조정이 두 번 생깁니다(FR14.5 중복). | BR1.4·BR5.5의 미반영 거래 조건에 "(이월 대기 조정 포함)"을 넣어 3.3과 맞추세요. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/functional-design/rules.md > BR3.1 logic | 주기 작업은 "운영 시작 월 이후이고 생성 실행이 COMPLETED가 아닌 가장 이른 달"을 만듭니다. 운영 시작 시각이 비어 있으면(BR1.2는 "있으면"이라 허용) 하한이 없어 첫 실행이 아주 오래된 달부터 돕니다. 또 한 달이 계속 실패해 RUNNING에 남으면 이후 달의 생성이 모두 막힙니다. | 운영 시작 시각이 없을 때는 가장 이른 원천 거래의 체크아웃 월을 하한으로 쓰거나 생성을 거부하세요. 실패한 달이 있어도 이후 달은 계속 진행하고, 실패한 달은 WARN을 남기게 정하세요. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/functional-design/functional-spec.md > 3.1 단계 3·4, rules.md > BR2.1 | 누적 환불은 "반영 기록된 원천 환불 합"입니다. 초안 갱신이 원천 환불 목록을 읽는 시점과 U9 수집이 환불을 커밋하는 시점이 겹쳐도 반영 기록이 환불 건별이라 누락은 생기지 않지만, 읽은 목록과 합계 계산이 같은 스냅샷이어야 합니다. 명세에는 이 점이 없습니다. | 갱신과 늦은 거래 조정이 원천 환불을 한 번 읽은 목록으로 계산하고 그 목록만 반영 기록하게 구현 노트에 적으세요. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/functional-design/functional-spec.md > 2절 (adjustmentType LATE_TRANSACTION, overrideReason, drafts) | 추가 경로·필드·열거값은 계약 4절 "추가 변경(안전)"에 해당하고 기존 소비자를 깨지 않습니다. 다만 inception 계약 문서(C7 StatementDetail)에는 반영돼 있지 않습니다. | 이 단위 완료 때 계약 요약 또는 단위 문서에 추가 항목(drafts 경로, overrideReason, LATE_TRANSACTION, overdue, 오류 코드)을 기록해 U11이 알게 하세요. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 수기 산술 검증(FR15 예시) | 100,000·10.5% → 10,500·89,500, 33,333 → 3,499·29,834, 합계 결제 183,333·환불 50,000·수수료 13,999·지급 119,334 일치 | BR2.1·BR2.2 정수 버림 식과 예시가 맞음 |
| 수기 산술 검증(FR18.3 예시) | 전액 환불 −90,000, 30,000 후 누적 50,000 환불에서 −27,000과 −18,000 일치 | BR5.2 식은 맞고, 이월 대기 중 기준값 정의만 결함(Major) |
| 추적표(traceability.json) 대조 | upstream 34건 모두 BR로 연결, 역방향은 BR10.2만 N/A(사유 있음) | 누락 없음 |

### Summary

금액 식, 상태 기계, 환불 반영 유일성, 늦은 거래 조정, 삭제 없는 초안 갱신(U9 원천이 추가 전용이라 타당), 권한·404 규칙, 추적성은 대체로 건전합니다. 가장 큰 결함은 BR5.2의 "직전 반영 지급액"이 이월 대기 중인 이전 환불 조정을 포함하는지 불명확해 부분 환불이 연달아 이월 대기될 때 호스트에게 이중 회수가 생길 수 있다는 점입니다. Major가 1건이라 판정 규칙상 READY이지만 구현 전에 BR5.2와 이월 대기 표 인덱스를 고치기를 강하게 권합니다. 나머지는 동시성 서술과 규칙 간 표현 불일치 수준의 Minor입니다.
