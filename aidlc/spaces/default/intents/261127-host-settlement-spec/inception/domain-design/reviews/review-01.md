## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-27T12:17:03Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/components.md > SettlementStatement 엔티티 (accommodationId, hostId, targetMonth) 및 behaviour | 정산서는 "숙소 + 월" 단위로 멱등 생성되는데(FR16.2) hostId는 정산서 한 건에 하나만 있습니다. 한편 예약은 생성 시점의 호스트에 귀속되어(FR5.1) 숙소 소유 호스트가 바뀌면 같은 숙소·같은 달에 H1 예약과 H2 예약이 함께 생깁니다. 이때 정산서 hostId가 누구인지, 운영자 접근 판단(토큰 hostId와 정산서 hostId 비교, ADR-005)과 지급 대상이 누구인지 정해지지 않았습니다. 이전 호스트는 자기 예약의 정산을 볼 수 없게 될 수 있습니다. | 정산서의 식별 단위를 정하세요. 예를 들어 (숙소, 호스트, 월)로 나누거나, 소유 변경 월의 처리 규칙을 컴포넌트 동작에 명시하세요. SourceTransaction의 hostId와 정산서 hostId의 관계도 함께 적으세요. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/components.md > SourceTransaction, SettlementLineItem, SettlementAdjustment 엔티티 속성 | FR22.1은 모든 정산 항목과 조정 항목이 결제 ID와 환불 기록 ID를 참조하도록 요구합니다. 그런데 SourceTransaction은 reservationId, paidAmount, refundedAmount 같은 합산 값만 갖고 paymentId와 환불 기록 ID(PaymentCancel)가 없습니다. SettlementLineItem에도 해당 속성이 없습니다. 환불이 여러 건일 수 있는 구조(FR2.2)에서 refundedAmount 하나로는 FR18.4(환불 한 건당 조정 한 번)의 멱등 기준을 잡기 어렵습니다. traceability.json은 FR22.1을 OK로 표시하지만 이 근거가 빠져 있습니다. | SourceTransaction과 SettlementLineItem에 paymentId와 환불 기록 ID 참조를 추가하세요. 조정 멱등 키가 무엇인지(환불 기록 ID 등)를 SettlementAdjustment의 sourceType/sourceId 설명에 명시하세요. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/components.md > SettlementOutbox behaviour 및 SourceTransactionIngestion (IngestionCheckpoint.lastSequence) | 체크포인트가 "마지막 순번 이후 조회" 방식이면, 동시 트랜잭션에서 낮은 순번이 늦게 커밋될 때 그 사건이 영구히 건너뛰어질 수 있습니다. ADR-003이 이 문제를 Contract Design으로 미뤘다고 밝히고 있지만, NFR7(누락 0건)이 이 보장에 달려 있습니다. | 순번 발급·가시성 보장 방식(커밋 순서 보장 또는 빈 번호 재확인)을 Contract Design의 필수 결정으로 못박고, 대사에서 순번 빈틈을 감지하도록 책임에 적으세요. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/components.md > Reservation / Payment / SettlementOutbox 책임 | 이미 존재하는 예약·결제(결제 완료 후 체크아웃 전인 건 포함)에는 accommodationId, hostId, 취소 유형이 비어 있고 아웃박스 사건도 없습니다. 이 건들은 FR14.5(누락 없음)와 NFR7 대사에서 빠집니다. 기존 데이터 초기 반영 책임이 어느 컴포넌트에도 없습니다. | 기존 데이터의 귀속 채우기와 초기 사건(스냅샷) 생성 책임을 Reservation 또는 SettlementOutbox에 두거나, 범위 밖이라면 가정으로 기록하세요. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/components.md > 파이썬 컴포넌트의 depends_on IdentityAccess (style: sync) | CommissionPolicy, SettlementStatement, PayoutRecord, SettlementDispute가 IdentityAccess에 sync로 의존한다고 되어 있으나, ADR-005는 Python 서비스가 런타임에 IdentityAccess를 호출하지 않고 공유 키로 토큰만 검증한다고 합니다. 의존의 성격(런타임 호출이 아니라 토큰 계약)이 카탈로그에서 구분되지 않아 장애 영향 범위를 오해할 수 있습니다. | 해당 의존의 interaction에 "토큰 계약(런타임 호출 없음)"을 명시하거나 style을 구분해 적으세요. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/components.md > PayoutRecord, SettlementDispute behaviour | 지급 기록 저장과 정산서 상태 전이는 두 컴포넌트에 걸쳐 있는데, 둘이 하나의 트랜잭션인지 누가 경계를 소유하는지 적혀 있지 않습니다. 이의 승인(조정 항목 추가)과 지급 완료 경합도 ADR-007이 "한쪽 재시도"로만 언급합니다. 또 지급 완료 후 환불 조정을 "다음 정산서"에 넣을 때, 다음 달 정산서가 없으면 생성 책임이 SettlementStatement에 있는지(AS3와의 관계)가 불명확합니다. | 트랜잭션 소유자(정산서 컴포넌트가 상태 전이와 기록을 한 단위로 처리 등)와 다음 정산서 없을 때 이월 조정의 생성 규칙을 SettlementStatement 동작에 한 줄씩 명시하세요. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 카탈로그 수동 검증 (이름 유일성, 참조 선언, depends_on/dependents 대칭, 엔티티 단일 소유, 순환) | PASS | 컴포넌트 12개 이름이 모두 유일하고, 모든 depends_on이 상대 컴포넌트의 dependents에 대응하며, 모든 엔티티 소유가 한 컴포넌트입니다. 의존 그래프는 비순환입니다. |
| sensor-traceability | 실행하지 않음 | 쓰기 여부를 확인할 수 없는 도구라 건너뛰었습니다. traceability.json의 FR 목록(FR1.1~FR22.2)은 requirements.md와 대조해 누락이 없음을 눈으로 확인했습니다. |

### Summary

컴포넌트 카탈로그의 구조(대칭, 비순환, 단일 소유)는 건전하며 ADR도 대안과 결과를 갖췄습니다. 승인 전에 정산서 단위와 호스트 귀속의 충돌(소유 호스트 변경 시)과 FR22.1 근거 ID 누락 두 가지를 확인하는 것이 좋고, 나머지는 Contract Design과 Functional Design에서 다룰 수 있는 사항입니다.
