## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-27T12:35:26Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/components.md > SettlementStatement 엔티티 (accommodationId, hostId, targetMonth) 및 behaviour | 정산서는 "숙소 + 월" 단위로 멱등 생성되는데(FR16.2) hostId는 정산서 한 건에 하나만 있습니다. 한편 예약은 생성 시점의 호스트에 귀속되어(FR5.1) 숙소 소유 호스트가 바뀌면 같은 숙소·같은 달에 H1 예약과 H2 예약이 함께 생깁니다. 이때 정산서 hostId가 누구인지, 운영자 접근 판단(토큰 hostId와 정산서 hostId 비교, ADR-005)과 지급 대상이 누구인지 정해지지 않았습니다. 이전 호스트는 자기 예약의 정산을 볼 수 없게 될 수 있습니다. | 정산서의 식별 단위를 정하세요. 예를 들어 (숙소, 호스트, 월)로 나누거나, 소유 변경 월의 처리 규칙을 컴포넌트 동작에 명시하세요. SourceTransaction의 hostId와 정산서 hostId의 관계도 함께 적으세요. | Resolved (reviewer) |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/components.md > SourceTransaction, SettlementLineItem, SettlementAdjustment 엔티티 속성 | FR22.1은 모든 정산 항목과 조정 항목이 결제 ID와 환불 기록 ID를 참조하도록 요구합니다. 그런데 SourceTransaction은 reservationId, paidAmount, refundedAmount 같은 합산 값만 갖고 paymentId와 환불 기록 ID(PaymentCancel)가 없습니다. SettlementLineItem에도 해당 속성이 없습니다. 환불이 여러 건일 수 있는 구조(FR2.2)에서 refundedAmount 하나로는 FR18.4(환불 한 건당 조정 한 번)의 멱등 기준을 잡기 어렵습니다. traceability.json은 FR22.1을 OK로 표시하지만 이 근거가 빠져 있습니다. | SourceTransaction과 SettlementLineItem에 paymentId와 환불 기록 ID 참조를 추가하세요. 조정 멱등 키가 무엇인지(환불 기록 ID 등)를 SettlementAdjustment의 sourceType/sourceId 설명에 명시하세요. | Resolved (reviewer) |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/components.md > SettlementOutbox behaviour 및 SourceTransactionIngestion (IngestionCheckpoint.lastSequence) | 체크포인트가 "마지막 순번 이후 조회" 방식이면, 동시 트랜잭션에서 낮은 순번이 늦게 커밋될 때 그 사건이 영구히 건너뛰어질 수 있습니다. ADR-003이 이 문제를 Contract Design으로 미뤘다고 밝히고 있지만, NFR7(누락 0건)이 이 보장에 달려 있습니다. | 순번 발급·가시성 보장 방식(커밋 순서 보장 또는 빈 번호 재확인)을 Contract Design의 필수 결정으로 못박고, 대사에서 순번 빈틈을 감지하도록 책임에 적으세요. | Resolved (reviewer) |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/components.md > Reservation / Payment / SettlementOutbox 책임 | 이미 존재하는 예약·결제(결제 완료 후 체크아웃 전인 건 포함)에는 accommodationId, hostId, 취소 유형이 비어 있고 아웃박스 사건도 없습니다. 이 건들은 FR14.5(누락 없음)와 NFR7 대사에서 빠집니다. 기존 데이터 초기 반영 책임이 어느 컴포넌트에도 없습니다. | 기존 데이터의 귀속 채우기와 초기 사건(스냅샷) 생성 책임을 Reservation 또는 SettlementOutbox에 두거나, 범위 밖이라면 가정으로 기록하세요. | Resolved (reviewer) |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/components.md > 파이썬 컴포넌트의 depends_on IdentityAccess (style: sync) | CommissionPolicy, SettlementStatement, PayoutRecord, SettlementDispute가 IdentityAccess에 sync로 의존한다고 되어 있으나, ADR-005는 Python 서비스가 런타임에 IdentityAccess를 호출하지 않고 공유 키로 토큰만 검증한다고 합니다. 의존의 성격(런타임 호출이 아니라 토큰 계약)이 카탈로그에서 구분되지 않아 장애 영향 범위를 오해할 수 있습니다. | 해당 의존의 interaction에 "토큰 계약(런타임 호출 없음)"을 명시하거나 style을 구분해 적으세요. | Resolved (reviewer) |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/components.md > PayoutRecord, SettlementDispute behaviour | 지급 기록 저장과 정산서 상태 전이는 두 컴포넌트에 걸쳐 있는데, 둘이 하나의 트랜잭션인지 누가 경계를 소유하는지 적혀 있지 않습니다. 이의 승인(조정 항목 추가)과 지급 완료 경합도 ADR-007이 "한쪽 재시도"로만 언급합니다. 또 지급 완료 후 환불 조정을 "다음 정산서"에 넣을 때, 다음 달 정산서가 없으면 생성 책임이 SettlementStatement에 있는지(AS3와의 관계)가 불명확합니다. | 트랜잭션 소유자(정산서 컴포넌트가 상태 전이와 기록을 한 단위로 처리 등)와 다음 정산서 없을 때 이월 조정의 생성 규칙을 SettlementStatement 동작에 한 줄씩 명시하세요. | Resolved (reviewer) |
| R-07 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/components.md > SettlementStatement 동작, PayoutRecord 동작, SettlementDispute 동작 및 엔티티 PayoutRecord, Dispute | `PayoutRecord`와 `Dispute` 행은 각각 `PayoutRecord`, `SettlementDispute` 컴포넌트가 소유합니다. 그런데 저장과 상태 전이는 `SettlementStatement`의 트랜잭션 안에서 일어난다고 되어 있습니다. 같은 정산 스키마를 쓰는 모듈 경계라 구현은 가능합니다. 다만 그 행을 실제로 쓰는 코드가 어느 컴포넌트에 있는지 읽는 사람이 추측해야 합니다. | `PayoutRecord`와 `SettlementDispute`는 검증과 기록 데이터를 만들어 넘기기만 하고 행 저장은 `SettlementStatement`가 수행하는지, 같은 트랜잭션에 참여하는지를 한 문장으로 명시하세요. Functional Design으로 미룰 경우 후속 결정 표에 넣으세요. | New |
| R-08 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/components.md > SettlementStatement 동작 대사 확인 및 SourceTransactionIngestion AttributionReview | 대사 결과는 미반영 사건 건수와 순번 빈틈만 다룹니다. 귀속 확인 필요(`AttributionReview`) 중 미해결 건은 원천 거래가 아니라서 초안과 확정에서 조용히 빠집니다. 확정 후 해결되면 "늦게 발견된 거래"가 되어, 지급 금액이 과소 계상된 정산서가 확정될 수 있습니다. | 대사 결과에 미해결 귀속 확인 건수를 포함하고, 확정 시 처리(차단 또는 경고)를 기존 Functional Design 결정 항목(확정 시 미반영 사건 처리)에 함께 넣으세요. | New |
| R-09 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/components.md > 엔티티 SettlementAdjustment, CarryoverAdjustment 유일 키 | 동작 설명은 조정이 "한 정산서 안에서" (원인 유형, 원인 ID)로 유일하다고 합니다. 엔티티 표의 유일 키는 정산서 범위 없이 sourceType+sourceId만 적혀 있습니다. 이월 대기 조정이 다음 정산서의 조정이 될 때 같은 원인 ID가 두 테이블에 존재합니다. 또 이의 조정은 `Dispute`를 가리키는 참조가 선언되지 않았습니다. | 유일 키 범위(전역 또는 정산서 단위)와 이월 대기가 조정으로 전환될 때의 처리(소비 후 이월 대기 행의 상태)를 명시하세요. `sourceType=DISPUTE`일 때의 참조 대상도 적으세요. | New |
| R-10 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/inception/domain-design/components.md > 파이썬 컴포넌트 5개의 depends_on IdentityAccess | 토큰 계약 의존에 `style: sync`가 남아 있습니다. 런타임 호출이 없다는 설명과 어긋나 도구나 독자가 호출 관계로 오해할 수 있습니다. 같은 이유로 "정산 서비스가 기존 스키마에 묶이지 않게 한다"는 근거와 달리 `SourceTransactionIngestion`이 기존 스키마의 아웃박스 테이블을 직접 읽습니다. 이것이 서비스 간 유일한 계약 표면이라는 점은 ADR-003과 일치하지만, 근거 문구는 "아웃박스 외에는 읽지 않는다"로 좁혀 써야 정확합니다. | 토큰 계약 의존의 style을 구분하거나 주석으로 호출이 아님을 밝히세요. 근거 문구를 "아웃박스 외 기존 테이블은 읽지 않는다"로 정정하세요. | New |

> R-01 Reviewer note: 정산서가 (숙소, 귀속 호스트, 월) 단위로 식별되고(`SettlementStatement` 유일 키 accommodationId+hostId+targetMonth), 원천 거래의 hostId가 정산서 hostId가 됩니다. 권한은 현재 소유가 아니라 귀속 호스트로 판단하도록 `AccommodationCatalog`, `IdentityAccess`, `SettlementStatement`에 일관되게 적혀 있습니다.

> R-02 Reviewer note: `SourceTransaction.paymentId`, 환불 기록 ID 단위의 `SourceRefund`, 환불 사건의 `refundId`가 추가되었습니다. 조정 멱등 키는 (sourceType, sourceId)로 명시되었고, 누적 환불은 원천 환불의 합으로 계산합니다.

> R-03 Reviewer note: 아웃박스 누락 방지가 Contract Design 필수 결정으로 확정 정책 표에 올라갔습니다. `SourceTransactionIngestion`에 순번 빈틈 감지 대사 책임이 있고, `SettlementStatement`가 생성·확정 전에 그 결과를 조회합니다.

> R-04 Reviewer note: 일회성 `SettlementBackfill` 컴포넌트가 추가되었습니다. 아웃박스를 거치고, 복원이 불확실하면 귀속 확인 필요로 표시하며, 재실행해도 사건이 중복되지 않습니다. 의존 대칭도 맞습니다.

> R-05 Reviewer note: 모든 interaction 앞에 `[런타임 호출]` 또는 `[토큰 계약]`이 붙었고, 다이어그램도 실선과 점선으로 구분합니다. 다만 토큰 계약 의존의 `style: sync`는 남아 있습니다(아래 새 지적 참조).

> R-06 Reviewer note: 정산서 변경(조정·상태 전이·완료 기록)의 트랜잭션 소유자가 `SettlementStatement`로 명시되었습니다. 다음 정산서가 없을 때는 이월 대기 조정(`CarryoverAdjustment`)으로 보관했다가 다음 달 초안 생성 때 붙이는 규칙이 있습니다.

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| aidlc engine sensor-traceability --stage domain-design | PASS (gaps 0, orphans 0, invalid 0, findings_count 0) | 추적 ID 누락이나 잘못된 참조가 없습니다. |
| 카탈로그 수작업 점검 (이름 유일성, 참조 선언, depends_on/dependents 대칭, 엔티티 단일 소유, 순환) | PASS | 13개 컴포넌트의 depends_on과 dependents가 모두 대칭입니다. 엔티티는 각각 한 컴포넌트만 소유합니다. 의존 그래프는 비순환입니다(Payment → Reservation → Inventory 등). 참조된 엔티티는 모두 정의되어 있습니다. |

### Summary

이전에 지적한 6건(R-01~R-06)은 모두 해결되었습니다. 정산서 식별 단위, 결제·환불 ID 기준 멱등성, 초기 반영, 트랜잭션 소유가 컴포넌트 설명과 엔티티에 일관되게 반영되어, 개발자가 구조적 추측 없이 Functional Design으로 넘어갈 수 있습니다. 새로 남은 4건은 모두 Minor이며 승인을 막지 않습니다. 그중 미해결 귀속 확인 건이 대사에서 빠지는 점은 Functional Design 결정에 포함하는 것을 권합니다.
