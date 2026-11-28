## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-28T15:51:09Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u2-settlement-outbox/functional-design/rules.md > BR1.2 and entities.md > SettlementEvent.eventType allowed_values_now | 허용 사건 유형 값이 UpperCamelCase(SettlementBackfilled 등)입니다. 그런데 계약 1.2절과 1.3절은 초기 반영 사건을 `eventType: SETTLEMENT_BACKFILLED`로 쓰고, 같은 예약의 `SETTLEMENT_BACKFILLED`가 다시 오면 멱등 처리한다고 적었습니다. 계약 C2의 Envelope는 eventType을 자유 문자열로만 두므로, 표에 실제로 저장되는 문자열이 계약 안에서 둘로 갈립니다. U7이 기록하는 값과 U9가 해석하는 값이 어긋나면 초기 반영 사건이 "처음 보는 유형"으로 조용히 무시됩니다. 이 설계는 불일치를 언급하지 않고 한쪽을 골랐습니다. | 저장되는 eventType 문자열 5종을 정확한 리터럴로 이 문서에 확정하고, SETTLEMENT_BACKFILLED와 SettlementBackfilled 중 어느 쪽인지 근거와 함께 적습니다. 계약 1.2절·1.3절 표기와 다르면 계약 쪽 정정 필요 사항으로 후속 단계(U7, U9)에 넘기는 목록에 올립니다. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u2-settlement-outbox/functional-design/functional-spec.md > WF3 and rules.md > BR4.3 | WF3과 BR4.3은 `findByAggregate`가 예약·결제 모두에 대해 "변경 전·후 상태와 원인"이 담긴 상태 이력을 준다고 말합니다. 그러나 FR4.1이 요구하는 변경 전·후 상태와 원인을 담은 사건은 계약 C2에서 ReservationStatusChanged(예약)뿐입니다. 결제에는 PaymentCompleted, PaymentRefunded만 있고 전·후 상태 필드가 없습니다. aggregateType=PAYMENT 조회가 FR4.1의 결제 상태 이력을 충족한다는 주장은 계약으로 뒷받침되지 않습니다. traceability.json은 FR4.1을 OK로 표시합니다. | 결제 상태 이력이 현재 C2 사건으로 충분한지 이 문서에 명시합니다. 충분하지 않으면 FR4.1 결제 쪽 공백을 계약(C2) 정정 사항으로 기록하고, WF3과 BR4.3의 서술을 "예약은 ReservationStatusChanged, 결제는 결제 사건 본문 범위"로 좁힙니다. traceability의 FR4.1 상태에 이 한계를 반영합니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u2-settlement-outbox/functional-design/entities.md > indexes 집합체 인덱스 | 집합체 인덱스에 sequence를 붙이는 이유를 "정렬까지 인덱스로 끝냄"이라고 적었습니다. InnoDB 보조 인덱스는 기본 키(sequence)를 자동으로 끝에 포함하므로 계약 C1의 (aggregate_type, aggregate_id) 인덱스만으로도 같은 효과가 납니다. 계약 C1과 다른 인덱스 정의를 새로 도입하는 근거가 약합니다. | 계약 C1 정의를 그대로 쓰거나, 쓴다면 근거를 정정합니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u2-settlement-outbox/functional-design/entities.md > SettlementEvent.eventType constraints and entity_constraints | eventType의 "영문 대문자로 시작하는 영문·숫자" 제약과 payload "JSON 객체" 제약이 DB 검사인지 라이브러리 검사인지 표시가 없습니다. aggregateType 등은 "DB 검사 제약"으로 명시했고 entity_constraints 목록에는 eventType 형식이 빠져 있습니다. DB 검사 제약은 MySQL 8.0.16 이상이어야 실제로 강제되는데 그 전제도 없습니다. | 각 제약을 DB와 라이브러리 중 어디서 강제하는지 표시하고, 검사 제약이 의존하는 MySQL 최소 버전을 후속 NFR 단계로 넘기는 목록에 적습니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u2-settlement-outbox/functional-design/rules.md > BR1.2, BR1.3 | 사건 유형과 집합체 유형이 서로 맞는지(예: ReservationStatusChanged를 aggregateType=PAYMENT로 기록)는 검사하지 않습니다. 또 payload가 C2 해당 메시지 스키마를 따르는지(계약 C3)도 라이브러리가 검증하지 않는다는 점이 명시되어 있지 않습니다. 호출 단위 책임이라는 서술은 entities.md 요약에만 있습니다. | 유형별 집합체 허용 조합을 규칙에 추가하거나, 검증하지 않고 호출 단위가 책임진다고 BR에 명시합니다. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u2-settlement-outbox/functional-design/traceability.json | 근거 목록에 NFR3이 있지만 규칙의 source에도 traceability에도 NFR3이 나타나지 않습니다. 멱등성(NFR3)과 연결되는 규칙은 BR2.1의 eventId 멱등 키뿐입니다. | NFR3을 BR2.1 등에 연결하거나, 근거 목록에서 빼고 이유를 적습니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| traceability check (read-only, manual) | FR4.1 is the only U2 FR row in the story map; the BR IDs in traceability.json (BR1.1 to BR4.3) all exist in rules.md | IDs resolve. The FR4.1 OK status is overstated for payments (see Major 2). |

### Summary

계약 C1의 컬럼과 타입은 유지했고 추가한 NOT NULL, 검사 제약, 인덱스는 구현 가능한 수준입니다. 다만 eventType 리터럴이 계약 안에서 SETTLEMENT_BACKFILLED와 SettlementBackfilled로 갈리는 점과, 결제 상태 이력이 FR4.1을 충족한다는 주장은 구현 전에 정리해야 합니다. Critical은 없고 Major가 2건이라 READY로 판정합니다.
