# U5 엔티티 모델: 결제·환불 정합성 (u5-payment-integrity)

> 근거 문서:
> - `inception/units-generation/unit-of-work.md`(U5)
> - `inception/domain-design/decisions.md`(ADR-008, ADR-009, ADR-012, ADR-015)
> - `inception/domain-design/components.md`(Payment, 엔티티 소유)
> - `inception/contract-design/contract-summary.md`(C2 PaymentCompleted·PaymentRefunded, C3, C6)
> - `inception/requirements-analysis/requirements.md`(FR1, FR2, FR3.1, FR4, FR6, FR7.1, AS7, NFR8)
> - `functional-design-questions.md`(Q1·Q2, 사람 결정 2026-11-29, 메시지 7bb0b4ab·3fa2f65e)
>
> 기존 스키마(공유 스키마)의 표입니다. 변경은 Flyway V7로만 합니다(ADR-009). 마이그레이션 검사(`check-destructive.sh`)가 DELETE, DROP, ALTER MODIFY/CHANGE를 막으므로, 기존 표에는 열 추가와 UPDATE만 합니다.
> 시각은 모두 UTC `DATETIME(6)`입니다(ADR-015, U1 V1_1 이후). 금액은 원 단위 정수입니다.
> 이 문서는 현 단계에서 정한 도메인 정책과, Code Generation에서 정할 구현 사항을 나눠 적습니다(project.md Corrections).

```yaml
entities:
  - name: PaymentAttempt
    description: 결제 요청 한 건의 기록(성공·실패 모두, FR6.1, ADR-008). 확정 결제와 따로 둡니다. 기존 실패·대기 결제 행의 이력도 여기에 복사합니다(Q1).
    storage: 새 표 payment_attempt (V7)
    attributes:
      - { name: id, logical_type: 64비트 정수, required: true, unique: true }
      - { name: reservationId, logical_type: 64비트 정수, required: false, references: reservation.id, note: "새 시도는 늘 채움. 기존 행 복사분은 원래 값(NULL일 수 있음, FD 리뷰 1차)" }
      - { name: requestedAmount, logical_type: 정수(원), required: true, note: 요청 본문의 금액 }
      - { name: expectedAmount, logical_type: 정수(원), required: false, note: "그때의 예약 총액. 기존 행 복사분은 없음" }
      - { name: result, logical_type: 열거, allowed_values: [SUCCEEDED, AMOUNT_MISMATCH, LEGACY_FAILED, LEGACY_PENDING], required: true }
      - { name: paymentId, logical_type: 64비트 정수, required: false, references: payment.id, note: "SUCCEEDED이면 만든 확정 결제. LEGACY_*이면 원래 payment 행 ID(보존, Q1)" }
      - { name: requestedBy, logical_type: 64비트 정수, required: false, note: "토큰의 회원 ID. 기존 행 복사분은 없음" }
      - { name: attemptedAt, logical_type: 시각(UTC), required: false, note: "Clock 시각. 기존 행 복사분은 원래 paid_at(없으면 없음)" }
      - { name: legacyStatus, logical_type: 문자열, max: 20, required: false, note: "기존 행 복사분의 원래 status(FAILED·PENDING)" }
    entity_constraints:
      - "기존 행 복사분은 원래 payment 행 하나당 한 번(paymentId 유일 + result LEGACY_*)"
    indexes:
      - { name: 예약별, columns: [reservationId, attemptedAt], purpose: 예약의 시도 이력 }
      - { name: 원래 결제 ID, columns: [paymentId], purpose: "기존 행 추적, 중복 복사 방지" }

  - name: Payment
    description: 예약의 확정 결제(FR6, ADR-008). 예약당 많아야 하나(기존 유일 키 `reservation_id`). 새 코드는 COMPLETED로 만들고 취소 때 CANCELED로 바꿉니다.
    storage: 기존 표 payment (열 추가)
    attributes:
      - { name: id, logical_type: 64비트 정수, required: true, unique: true, note: 기존 그대로 }
      - { name: reservationId, logical_type: 64비트 정수, required: false, unique: true, note: "기존 유일 키. 기존 FAILED 행은 V7에서 NULL로 연결만 끊음(Q1)" }
      - { name: amount, logical_type: 정수(원), required: true }
      - { name: status, logical_type: 열거, allowed_values: [COMPLETED, CANCELED, FAILED, PENDING], required: false, note: "새 코드는 COMPLETED·CANCELED만 씀. FAILED·PENDING은 기존 행에만 남음" }
      - { name: paidAt, logical_type: 시각(UTC), required: false, note: "확정 결제에만 기록(FR6.2). 새 코드는 늘 채움" }
      - { name: createdAt, logical_type: 시각(UTC), required: false, note: "V7 추가(FR4.2). 새 행은 늘 채움, 기존 행은 paid_at으로 채움(없으면 없음)" }
      - { name: updatedAt, logical_type: 시각(UTC), required: false, note: "V7 추가(FR4.2). 상태가 바뀔 때마다 갱신" }
    entity_constraints:
      - "예약에 연결된(reservationId 있음) 행은 새 코드 기준으로 COMPLETED 또는 CANCELED이고 paidAt이 있다. 기존 PENDING 행만 예외(Q1, 결제 차단)"
      - "열 타입은 바꾸지 않는다(ALTER MODIFY 금지). 새 열은 NULL 허용으로 추가하고 코드가 채운다"

  - name: PaymentCancel
    description: 환불 기록(FR2, ADR-008, ADR-012). 환불 한 건 = 한 행. 정산 조정의 멱등 키(refundId)입니다.
    storage: 기존 표 payment_cancel (열 추가)
    attributes:
      - { name: id, logical_type: 64비트 정수, required: true, unique: true, note: "사건의 refundId" }
      - { name: paymentId, logical_type: 64비트 정수, required: true, references: payment.id }
      - { name: refundAmount, logical_type: 정수(원), required: true, min: 1, note: "현행 정책은 결제 금액 전액(FR2.2)" }
      - { name: canceledAt, logical_type: 시각(UTC), required: true }
      - { name: reason, logical_type: 문자열, max: 255, required: false, note: "요청 본문 reason(선택). 기존 열 길이 그대로" }
      - { name: cancelType, logical_type: 열거, allowed_values: [CUSTOMER_CANCEL], required: false, note: "V7 추가(FR2.1, FR3.1). 새 행은 늘 채움. 물리 타입은 U4 CancelType을 그대로 써서 enum('CUSTOMER_CANCEL','UNPAID_EXPIRED')이고, U5가 쓰는 값은 CUSTOMER_CANCEL뿐(코드 생성에서 확정)" }
      - { name: createdAt, logical_type: 시각(UTC), required: false, note: V7 추가 }
    entity_constraints:
      - "한 결제의 환불 합 ≤ 결제 금액(코드가 확인, 부분 환불 구조 FR2.2)"
    indexes:
      - { name: 결제별, columns: [paymentId], purpose: "기존 외래 키 인덱스 그대로" }

relationships:
  - { from: Reservation, to: Payment, cardinality: "1 : 0..1", direction: "확정 결제(기존 mappedBy 그대로)" }
  - { from: Reservation, to: PaymentAttempt, cardinality: "1 : 0..N" }
  - { from: Payment, to: PaymentCancel, cardinality: "1 : 0..N" }
  - { from: PaymentAttempt, to: Payment, cardinality: "0..1 : 0..1", direction: "성공 시도가 만든 확정 결제, 또는 복사한 원래 행" }
```

## 요약

- **PaymentAttempt**는 새 표입니다. 성공·실패를 모두 남기고, 기존 표에 있던 실패·대기 결제의 이력(원래 결제 ID·예약 ID·상태·금액·시각)도 보존합니다.
- **Payment**는 기존 표를 그대로 쓰는 확정 결제입니다. 예약당 하나라는 기존 유일 키를 그대로 씁니다. 금액 불일치는 더 이상 이 표에 쓰지 않습니다.
- **PaymentCancel**은 기존 표에 취소 유형과 생성 시각을 더한 환불 기록입니다. 지금까지는 코드가 이 표에 쓰지 않았습니다(baseline A1).

## Flyway V7 데이터 처리 (사람 결정 Q1)

1. `payment_attempt` 표를 만듭니다.
2. 기존 `payment` 행 중 status가 FAILED 또는 PENDING인 행을 `payment_attempt`로 복사합니다.
   - result는 `LEGACY_FAILED` 또는 `LEGACY_PENDING`입니다.
   - 원래 행 ID는 paymentId에, 원래 reservation_id·amount·paid_at·status는 각각 reservationId·requestedAmount·attemptedAt·legacyStatus에 넣습니다.
   - 원래 행은 지우지 않습니다.
   - 원래 reservation_id가 NULL인 행도 그대로 복사합니다. 이미 복사한 원래 행(같은 paymentId의 LEGACY_* 시도)은 다시 복사하지 않습니다(NOT EXISTS).
   - MySQL DDL은 롤백되지 않으므로, 표 만들기는 `CREATE TABLE IF NOT EXISTS`, 열 추가는 V7 한 번으로 둡니다. 실패하면 Flyway 이력으로 막히고 사람이 복구합니다(U1 절차).
3. FAILED 행만 `reservation_id`를 NULL로 바꿔 예약 연결을 끊습니다. 금액 불일치로 즉시 확정된 최종 실패라서, 그 예약은 다시 결제할 수 있습니다.
4. PENDING 행은 그대로 둡니다. 예약 연결도 유지하고, 그 예약의 결제는 409로 막습니다(BR1.4).
   - PG 연동이 없어(AS7) 상태를 확인할 수 없고, PENDING을 만드는 코드도 없습니다. 그래서 이중 결제 가능성을 막는 쪽을 택합니다.
   - 그 예약은 미결제 만료 배치가 정리하므로 재고는 영구 점유되지 않습니다(질문 파일의 확인 결과).
5. `payment`에 `created_at`·`updated_at`을, `payment_cancel`에 `cancel_type`·`created_at`을 더합니다(NULL 허용). 기존 `payment` 행의 `created_at`·`updated_at`은 `paid_at`으로 채웁니다.
6. 적용 뒤 마이그레이션 실행기(`yeogi-migration`)가 "예약에 연결된 채 남은 PENDING 결제 수"를 로그로 남깁니다. 0보다 크면 WARN입니다. 정리는 사람이 따로 정합니다.
