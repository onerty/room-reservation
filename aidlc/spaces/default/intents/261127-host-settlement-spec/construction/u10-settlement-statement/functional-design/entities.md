# U10 엔티티 모델: 정산서 (u10-settlement-statement)

> 근거 문서:
> - `inception/units-generation/unit-of-work.md`(U10)
> - `inception/domain-design/components.md`(SettlementStatement, PayoutRecord, 엔티티 소유, 정산서 상태)
> - `inception/domain-design/decisions.md`(ADR-007, ADR-011, ADR-012, ADR-014, ADR-015)
> - `inception/contract-design/contract-summary.md`(1.1절 확정 전 점검, 1.3절 초기 반영 환불, C7·C8, C9)
> - `inception/requirements-analysis/requirements.md`(FR11, FR14~FR20, FR22, FR23.1, NFR1~NFR7)
> - `functional-design-questions.md`(Q1~Q4, 사람 결정 2026-11-29, 메시지 ec4b1de3: 모두 A)
>
> 모든 표는 정산 전용 스키마(ADR-002)에 Alembic 다음 리비전으로 만듭니다. U9의 원천 거래·원천 환불은 읽기만 하고, 이 단위는 원천 쪽을 바꾸지 않습니다.
> 행 삭제 경로는 두지 않습니다(NFR5). 초안을 다시 만들 때도 항목을 지우지 않습니다. 원천 거래는 추가만 되므로, 초안 갱신은 새 항목 추가와 초안 항목 값 갱신만으로 충분합니다(BR3.2).
> 이 문서에는 현 단계에서 정한 도메인 정책과, 후속 단계(NFR·Code Generation)에서 정할 구현 사항을 나눠 적습니다(project.md Corrections).

```yaml
entities:
  - name: SettlementStatement
    description: (숙소, 귀속 호스트, 대상 월) 하나에 대한 금전 의무(ADR-011, ADR-014). 정산 항목·조정 항목·상태 이력을 묶는 집합체의 뿌리입니다(ADR-007).
    storage: 표 settlement_statement
    attributes:
      - { name: id, logical_type: 64비트 정수, required: true, unique: true, note: 기본 키 }
      - { name: accommodationId, logical_type: 64비트 정수, required: true }
      - { name: hostId, logical_type: 64비트 정수, required: true, note: "원천 거래의 귀속 호스트 ID(예약 시점 호스트). 현재 소유자가 아님" }
      - { name: targetMonth, logical_type: 날짜, required: true, constraints: ["그 달 1일(KST 달력)"] }
      - { name: status, logical_type: 열거, allowed_values: [DRAFT, PAYOUT_PENDING, RECOVERY_PENDING, NO_ACTION_REQUIRED, PAID, RECOVERED], required: true, default: DRAFT }
      - { name: lineTotal, logical_type: 부호 있는 64비트 정수(원), required: true, default: 0, note: "Σ 정산 항목 지급액" }
      - { name: adjustmentTotal, logical_type: 부호 있는 64비트 정수(원), required: true, default: 0, note: "Σ 조정 항목 금액" }
      - { name: totalAmount, logical_type: 부호 있는 64비트 정수(원), required: true, default: 0, constraints: ["= lineTotal + adjustmentTotal"] }
      - { name: payoutDueDate, logical_type: 날짜, required: true, note: "대상 월 다음 달 10일(FR17.4)" }
      - { name: confirmedAt, logical_type: 시각(UTC), required: false }
      - { name: confirmedBy, logical_type: 문자열, max: 64, required: false, note: 관리자 토큰 sub }
      - { name: confirmOverrideReason, logical_type: 문자열, max: 500, required: false, note: "관련 대사 경고를 사유로 넘기고 확정한 경우만(BR8.3)" }
      - { name: version, logical_type: 정수, required: true, default: 1, min: 1, note: "내용이나 상태가 바뀔 때마다 1 증가. If-Match 값" }
      - { name: createdAt, logical_type: 시각(UTC), required: true }
      - { name: updatedAt, logical_type: 시각(UTC), required: true }
    entity_constraints:
      - "(accommodationId, hostId, targetMonth) 유일(FR14.1, ADR-011)"
      - "totalAmount = lineTotal + adjustmentTotal (NFR4)"
      - "status가 DRAFT가 아니면 confirmedAt·confirmedBy가 있다"
      - "targetMonth는 운영 시작 월 이후(FR23.1)"
    indexes:
      - { name: 대상 월·상태, columns: [targetMonth, status], purpose: 관리자 목록 }
      - { name: 호스트·대상 월, columns: [hostId, targetMonth], purpose: 운영자 목록 }
      - { name: 숙소·호스트·대상 월(유일), columns: [accommodationId, hostId, targetMonth], purpose: "식별과 다음 정산서 찾기(BR5.4)" }

  - name: SettlementLineItem
    description: 원천 거래 한 건의 계산 결과(FR15). 원천 거래마다 정산 항목은 많아야 하나입니다(FR14.5).
    storage: 표 settlement_line_item
    attributes:
      - { name: id, logical_type: 64비트 정수, required: true, unique: true }
      - { name: statementId, logical_type: 64비트 정수, required: true, references: SettlementStatement.id }
      - { name: sourceTransactionId, logical_type: 64비트 정수, required: true, unique: true, references: "U9 SourceTransaction.id" }
      - { name: reservationId, logical_type: 64비트 정수, required: true }
      - { name: paymentId, logical_type: 64비트 정수, required: true }
      - { name: checkOutDate, logical_type: 날짜, required: true }
      - { name: paidAmount, logical_type: 정수(원), required: true, min: 0, max: 2147483647 }
      - { name: refundAmountTotal, logical_type: 정수(원), required: true, min: 0, constraints: ["≤ paidAmount", "= backfilledRefundAmount + Σ 이 항목에 반영된 원천 환불"] }
      - { name: backfilledRefundAmount, logical_type: 정수(원), required: true, min: 0, default: 0, note: "초기 반영 합산 환불(계약 1.3절). 내역 표시용(Q4)" }
      - { name: appliedRateBasisPoints, logical_type: 정수, required: true, min: 0, max: 9999, note: "원천 거래에 고정된 값(FR13.1)" }
      - { name: appliedRateVersionId, logical_type: 64비트 정수, required: true, note: "U8 수수료율 버전 ID(FR22.1)" }
      - { name: commission, logical_type: 정수(원), required: true, min: 0 }
      - { name: payoutAmount, logical_type: 정수(원), required: true, min: 0 }
      - { name: createdAt, logical_type: 시각(UTC), required: true }
      - { name: updatedAt, logical_type: 시각(UTC), required: true, note: "초안일 때만 바뀜" }
    entity_constraints:
      - "commission = floor((paidAmount − refundAmountTotal) × appliedRateBasisPoints / 10000) (BR2.1)"
      - "payoutAmount = paidAmount − refundAmountTotal − commission (BR2.2)"
      - "정산서가 DRAFT가 아니면 바뀌지 않는다(FR17.2)"
    indexes: [{ name: 정산서별, columns: [statementId], purpose: 상세 조회·합계 }]

  - name: SettlementAdjustment
    description: 확정 후 생긴 증감(FR18, FR21.3, Q2). 원인 키 (sourceType, sourceId)로 유일합니다(ADR-012).
    storage: 표 settlement_adjustment
    attributes:
      - { name: id, logical_type: 64비트 정수, required: true, unique: true }
      - { name: statementId, logical_type: 64비트 정수, required: true, references: SettlementStatement.id }
      - { name: adjustmentType, logical_type: 열거, allowed_values: [REFUND, LATE_TRANSACTION, DISPUTE, CARRYOVER], required: true, note: "CARRYOVER는 원인 정산서가 처리 완료라 다른 정산서에 붙은 조정(원인은 sourceType)" }
      - { name: sourceType, logical_type: 열거, allowed_values: [REFUND, TRANSACTION, DISPUTE], required: true }
      - { name: sourceId, logical_type: 문자열, max: 64, required: true, note: "원천 환불 refundId, 원천 거래 ID, 이의 ID" }
      - { name: sourceTransactionId, logical_type: 64비트 정수, required: false, note: "REFUND·TRANSACTION 원인일 때 그 원천 거래(직전 반영 지급액 계산, FR22.1)" }
      - { name: amount, logical_type: 부호 있는 정수(원), required: true, note: "0원일 수 있음(끝전 버림으로 재계산 지급액이 같은 경우)" }
      - { name: previousPayoutAmount, logical_type: 정수(원), required: false, note: "REFUND·TRANSACTION 원인: 직전까지 반영된 그 거래의 지급액" }
      - { name: recalculatedPayoutAmount, logical_type: 정수(원), required: false, note: "REFUND·TRANSACTION 원인: 이번 반영 후 지급액" }
      - { name: originStatementId, logical_type: 64비트 정수, required: false, note: "원인 거래의 정산서(체크아웃 월). CARRYOVER이면 처리 완료된 그 정산서" }
      - { name: reason, logical_type: 문자열, max: 500, required: true }
      - { name: createdAt, logical_type: 시각(UTC), required: true }
      - { name: createdBy, logical_type: 문자열, max: 64, required: true, note: "system 또는 관리자 sub" }
    entity_constraints:
      - "(sourceType, sourceId) 유일(FR18.4, ADR-012)"
      - "REFUND·TRANSACTION 원인이면 amount = recalculatedPayoutAmount − previousPayoutAmount (FR18.3)"
    indexes:
      - { name: 정산서별, columns: [statementId], purpose: 상세·합계 }
      - { name: 원천 거래별, columns: [sourceTransactionId], purpose: "직전 반영 지급액(BR5.2)" }

  - name: CarryoverAdjustment
    description: 붙일 다음 정산서가 아직 없는 이월 대기 조정(FR18.5, ADR-014). 다음 초안 생성 때 정산서에 붙습니다.
    storage: 표 carryover_adjustment
    attributes:
      - { name: id, logical_type: 64비트 정수, required: true, unique: true }
      - { name: accommodationId, logical_type: 64비트 정수, required: true }
      - { name: hostId, logical_type: 64비트 정수, required: true }
      - { name: sourceType, logical_type: 열거, allowed_values: [REFUND, TRANSACTION], required: true, note: "DISPUTE는 이월하지 않음(FR21.1)" }
      - { name: sourceId, logical_type: 문자열, max: 64, required: true }
      - { name: sourceTransactionId, logical_type: 64비트 정수, required: true }
      - { name: amount, logical_type: 부호 있는 정수(원), required: true }
      - { name: previousPayoutAmount, logical_type: 정수(원), required: true }
      - { name: recalculatedPayoutAmount, logical_type: 정수(원), required: true }
      - { name: originStatementId, logical_type: 64비트 정수, required: true, references: SettlementStatement.id }
      - { name: reason, logical_type: 문자열, max: 500, required: true }
      - { name: status, logical_type: 열거, allowed_values: [PENDING, APPLIED], required: true }
      - { name: appliedStatementId, logical_type: 64비트 정수, required: false, references: SettlementStatement.id }
      - { name: appliedAdjustmentId, logical_type: 64비트 정수, required: false, references: SettlementAdjustment.id }
      - { name: createdAt, logical_type: 시각(UTC), required: true }
      - { name: appliedAt, logical_type: 시각(UTC), required: false }
    entity_constraints:
      - "(sourceType, sourceId) 유일"
      - "APPLIED이면 appliedStatementId·appliedAdjustmentId·appliedAt이 있다"
    indexes:
      - { name: 숙소·호스트·상태, columns: [accommodationId, hostId, status], purpose: 초안 생성 때 대기 조정 찾기 }
      - { name: 원천 거래별, columns: [sourceTransactionId], purpose: "직전 반영 지급액(BR5.2), 늦은 거래 반영 여부(BR5.5)" }

  - name: RefundReflection
    description: 원천 환불 한 건이 어디에 반영됐는지(정산 항목 또는 조정). 한 환불은 한 곳에만 반영됩니다(FR18.4). 정산 항목 환불 내역 표시(Q4)와 미반영 환불 찾기에 씁니다.
    storage: 표 refund_reflection
    attributes:
      - { name: sourceRefundId, logical_type: 64비트 정수, required: true, unique: true, note: "U9 SourceRefund.id. 기본 키" }
      - { name: refundId, logical_type: 64비트 정수, required: true, note: 기존 서비스 환불 기록 ID }
      - { name: sourceTransactionId, logical_type: 64비트 정수, required: true }
      - { name: lineItemId, logical_type: 64비트 정수, required: false, references: SettlementLineItem.id }
      - { name: adjustmentKey, logical_type: 문자열, max: 80, required: false, note: "조정·이월 대기 조정의 원인 키 'REFUND:<refundId>' 또는 'TRANSACTION:<id>'" }
      - { name: reflectedAt, logical_type: 시각(UTC), required: true }
    entity_constraints: ["lineItemId와 adjustmentKey 중 정확히 하나가 있다"]
    indexes: [{ name: 원천 거래별, columns: [sourceTransactionId] }, { name: 항목별, columns: [lineItemId] }]

  - name: StatementStatusHistory
    description: 정산서 상태 변경 한 건(FR19.3). 생성(없음 → DRAFT)도 남깁니다.
    storage: 표 statement_status_history
    attributes:
      - { name: id, logical_type: 64비트 정수, required: true, unique: true }
      - { name: statementId, logical_type: 64비트 정수, required: true, references: SettlementStatement.id }
      - { name: fromStatus, logical_type: 열거, required: false, note: "생성이면 없음" }
      - { name: toStatus, logical_type: 열거, required: true }
      - { name: totalAmountAtChange, logical_type: 부호 있는 64비트 정수(원), required: true }
      - { name: actorType, logical_type: 열거, allowed_values: [ADMIN, SYSTEM], required: true }
      - { name: actorId, logical_type: 문자열, max: 64, required: true, note: "관리자 sub 또는 system" }
      - { name: cause, logical_type: 열거, allowed_values: [CREATED, CONFIRMED, ADJUSTED, PAID, RECOVERED], required: true }
      - { name: reason, logical_type: 문자열, max: 500, required: false, note: "확정 경고 넘김 사유, 조정 원인 키" }
      - { name: warnings, logical_type: JSON, required: false, note: "확정 시 경고 요약(관련·전역 건수와 유형). 값 본문 없음" }
      - { name: changedAt, logical_type: 시각(UTC), required: true }
    indexes: [{ name: 정산서별, columns: [statementId, changedAt] }]

  - name: PayoutRecord
    description: 지급 완료·회수 완료 기록(FR19.2, FR19.5). 정산서마다 많아야 하나입니다. 실제 송금은 없습니다.
    storage: 표 payout_record
    attributes:
      - { name: id, logical_type: 64비트 정수, required: true, unique: true }
      - { name: statementId, logical_type: 64비트 정수, required: true, unique: true, references: SettlementStatement.id }
      - { name: recordType, logical_type: 열거, allowed_values: [PAID, RECOVERED], required: true }
      - { name: processedAmount, logical_type: 부호 있는 64비트 정수(원), required: true, note: "기록 시점의 정산서 합계(FR19.5). PAID는 양수, RECOVERED는 음수" }
      - { name: recordedAt, logical_type: 시각(UTC), required: true }
      - { name: recordedBy, logical_type: 문자열, max: 64, required: true }
      - { name: memo, logical_type: 문자열, max: 500, required: false }

  - name: StatementGenerationRun
    description: 대상 월 초안 생성 실행 기록. 월 생성이 끝났는지 판단하고(BR3.1, BR5.5), 실행 시간을 남깁니다(NFR1).
    storage: 표 statement_generation_run
    attributes:
      - { name: targetMonth, logical_type: 날짜, required: true, unique: true, note: 기본 키 }
      - { name: status, logical_type: 열거, allowed_values: [RUNNING, COMPLETED], required: true }
      - { name: startedAt, logical_type: 시각(UTC), required: true }
      - { name: completedAt, logical_type: 시각(UTC), required: false }
      - { name: statementsCreated, logical_type: 정수, required: true, default: 0 }
      - { name: statementsRefreshed, logical_type: 정수, required: true, default: 0 }
      - { name: triggeredBy, logical_type: 문자열, max: 64, required: true, note: "system 또는 관리자 sub" }

relationships:
  - { from: SettlementStatement, to: SettlementLineItem, cardinality: "1 : 0..N", direction: "정산서가 항목을 가짐" }
  - { from: SettlementStatement, to: SettlementAdjustment, cardinality: "1 : 0..N" }
  - { from: SettlementStatement, to: StatementStatusHistory, cardinality: "1 : 1..N" }
  - { from: SettlementStatement, to: PayoutRecord, cardinality: "1 : 0..1" }
  - { from: SettlementStatement, to: CarryoverAdjustment, cardinality: "1 : 0..N", direction: "원인 정산서(originStatementId)와 붙은 정산서(appliedStatementId)" }
  - { from: SettlementLineItem, to: "U9 SourceTransaction", cardinality: "0..1 : 1", direction: "항목이 원천 거래를 참조(ID)" }
  - { from: RefundReflection, to: "U9 SourceRefund", cardinality: "0..1 : 1" }
  - { from: RefundReflection, to: SettlementLineItem, cardinality: "0..N : 0..1" }
```

## 요약

- **SettlementStatement**가 집합체의 뿌리입니다. 정산 항목, 조정, 상태 이력, 지급 기록의 변경은 모두 정산서 행을 잠근 하나의 트랜잭션에서 하고, 그때마다 `version`을 올립니다(ADR-014).
- **SettlementLineItem**은 원천 거래 하나에 많아야 하나입니다. 같은 원천 거래가 두 정산 항목에 들어가는 일은 유일 제약으로 막습니다(FR14.5). 확정 후에는 바뀌지 않습니다.
- **SettlementAdjustment**는 확정 후 생긴 증감이고, 원인 키로 한 번만 만듭니다. 원인은 확정 후 환불(REFUND), 늦게 발견된 거래(LATE_TRANSACTION, Q2), 이의 승인(DISPUTE, U11)입니다. 처리가 끝난 정산서 대신 다른 정산서에 붙으면 CARRYOVER입니다.
- **CarryoverAdjustment**는 붙일 정산서가 아직 없는 조정입니다. 다음 초안 생성 때 붙고, 대상 거래가 없으면 조정만 있는 정산서를 만듭니다(FR18.5).
- **RefundReflection**은 원천 환불 한 건이 정산 항목에 반영됐는지, 조정으로 반영됐는지를 기록합니다. 미반영 환불 찾기, 한 번만 반영하기, 환불 내역 표시(Q4)의 기준입니다.
- **StatementStatusHistory**, **PayoutRecord**, **StatementGenerationRun**은 이력과 실행 기록입니다.

## 물리 타입과 잠금 (Code Generation이 따름)

- 금액: 항목 금액은 원천 거래와 같은 `INT`입니다. 합계·조정·처리 금액은 한 달 합계가 21억 원을 넘을 수 있어 `BIGINT`(부호 있음)입니다.
- 수수료율: basis points `INT`(U8과 같음)이고, 응답에서는 `"10.50"` 문자열로 바꿉니다(계약 공통 규칙).
- 시각: `DATETIME(6)` UTC(U8 `UtcDateTime`). 날짜(`targetMonth`, `checkOutDate`, `payoutDueDate`)는 `DATE`(KST 달력).
- 열거: `VARCHAR` + 검사 제약(U9와 같은 방식).
- 외래 키: 정산서 하위 표 → `settlement_statement.id`. U9 표(원천 거래·원천 환불)는 같은 스키마이므로 `settlement_line_item.source_transaction_id`와 `refund_reflection.source_refund_id`에 외래 키를 겁니다.
- 잠금(구현 세부, 사람 승인 불필요)
  - 정산서를 바꾸는 모든 처리는 `SELECT … FOR UPDATE`로 정산서 행을 잠근 뒤 상태와 `version`을 확인하고, 바꾸면 `version + 1`입니다.
  - API 요청은 `If-Match`의 version이 잠근 행의 version과 다르면 409입니다. 그래서 동시에 온 요청 중 하나만 먼저 반영되고, 나중 요청은 바뀐 상태로 다시 판단합니다(FR19.5).
  - 정산서 작업(초안 생성, 확정 후 반영)은 이름 잠금 `statement_jobs`(U8 `settlement_lock` 행) 하나로 한 번에 하나만 실행합니다.
  - 새 정산서 만들기는 유일 키 충돌 시 다시 읽는 방식입니다.
