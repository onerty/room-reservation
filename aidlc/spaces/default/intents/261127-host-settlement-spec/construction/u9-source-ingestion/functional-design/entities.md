# U9 엔티티 모델: 원천 사건 수집 (u9-source-ingestion)

> 근거 문서:
> - `inception/units-generation/unit-of-work.md`(U9)
> - `inception/contract-design/contract-summary.md`(1.1~1.4절, C1, C2, C7 관리자 API, C9 모듈 인터페이스)
> - `inception/domain-design/decisions.md`(ADR-002, ADR-003, ADR-012, ADR-013, ADR-015)
> - `inception/requirements-analysis/requirements.md`(FR13.1, FR14.4, FR22.1, FR23.3, NFR3, NFR5, NFR7)
> - `inception/delivery-planning/bolt-plan.md`(워킹 스켈레톤, B2)
>
> 이 단계에 배정된 결정은 세 가지입니다(github-tracking.md 구현 단계 실행 기준, 이슈 #6).
> - 격리·보류·충돌·빈틈의 저장 구조와 재처리
> - U9 엔티티의 타입·제약·인덱스·잠금 방식
> - 끝단 간 테스트용 스키마와 정리 방법(functional-spec 6절)
>
> 모든 표는 정산 전용 스키마(ADR-002)에 Alembic 리비전으로 만듭니다(U8 체계). 기존 스키마의 아웃박스·결제·환불·예약 표는 읽기만 합니다. 삭제 경로는 두지 않습니다(NFR5).
> 이 단계는 현 단계에서 정한 도메인 정책과, 후속 단계에서 정할 구현 사항(값, 모듈 배치)을 나눠 적습니다(project.md Corrections).

```yaml
entities:
  - name: IngestionState
    description: 수집기의 확정 위치(committedPosition). 그 아래의 모든 순번은 처리됐거나 만료 빈틈입니다(계약 1.1절 3).
    storage: 표 ingestion_state (행 1개)
    attributes:
      - { name: id, logical_type: 정수, required: true, unique: true, constraints: ["값 1 고정"] }
      - { name: committedPosition, logical_type: 64비트 정수, required: true, min: 0, default: 0 }
      - { name: scannedPosition, logical_type: 64비트 정수, required: true, min: 0, default: 0, note: "지금까지 읽은 가장 큰 순번. 다음 읽기 시작점(BR1.1)" }
      - { name: lastRunAt, logical_type: 시각(UTC), required: false, note: "마지막으로 수집이 끝난 시각(DB 시각)" }
    entity_constraints: ["committedPosition과 scannedPosition은 줄지 않는다", "committedPosition ≤ scannedPosition"]

  - name: OutboxGap
    description: 읽은 범위 안에서 비어 있던 아웃박스 순번(계약 1.1절 2~6).
    storage: 표 outbox_gap
    attributes:
      - { name: sequence, logical_type: 64비트 정수, required: true, unique: true, note: 기본 키 }
      - { name: status, logical_type: 열거, allowed_values: [PENDING, EXPIRED, RESOLVED], required: true }
      - { name: firstSeenAt, logical_type: 시각(UTC), required: true, note: "처음 발견한 DB 시각" }
      - { name: expiredAt, logical_type: 시각(UTC), required: false }
      - { name: resolvedAt, logical_type: 시각(UTC), required: false }
      - { name: resolution, logical_type: 열거, allowed_values: [EVENT_ARRIVED, ROLLBACK_CONFIRMED], required: false }
      - { name: resolvedBy, logical_type: 문자열, max: 64, required: false, note: "ROLLBACK_CONFIRMED일 때 관리자 sub" }
      - { name: reason, logical_type: 문자열, max: 500, required: false, note: "ROLLBACK_CONFIRMED일 때 필수" }
    indexes: [{ name: status 인덱스, columns: [status], purpose: "미해결 빈틈 재조회, 대사" }]

  - name: ProcessedEvent
    description: 한 번이라도 읽은 사건. eventId 멱등 키(NFR3, 계약 C2 처리 규칙).
    storage: 표 processed_event
    attributes:
      - { name: eventId, logical_type: UUID 문자열(36), required: true, unique: true, note: 기본 키 }
      - { name: sequence, logical_type: 64비트 정수, required: true, unique: true }
      - { name: eventType, logical_type: 문자열, max: 50, required: true }
      - { name: aggregateType, logical_type: 문자열, max: 30, required: true }
      - { name: aggregateId, logical_type: 64비트 정수, required: true }
      - { name: occurredAt, logical_type: 시각(UTC), required: true }
      - { name: outcome, logical_type: 열거, allowed_values: [APPLIED, DUPLICATE, IGNORED, QUARANTINED, HELD, EXCLUDED], required: true }
      - { name: processedAt, logical_type: 시각(UTC), required: true }
    indexes: [{ name: 유형·발생 시각 인덱스, columns: [eventType, occurredAt], purpose: 대사 날짜별 집계 }]

  - name: SourceTransaction
    description: 결제 단위 원천 거래. 정산 항목의 근거(FR22.1). 확정 결제 1건 = 1행.
    storage: 표 source_transaction
    attributes:
      - { name: id, logical_type: 64비트 정수, required: true, unique: true }
      - { name: paymentId, logical_type: 64비트 정수, required: true, unique: true, note: "기존 서비스 결제 ID" }
      - { name: reservationId, logical_type: 64비트 정수, required: true, unique: true, note: "한 예약의 확정 결제는 최대 1건(FR6.1)" }
      - { name: accommodationId, logical_type: 64비트 정수, required: true, note: "예약 시점 귀속(FR5.1, C2 Attribution)" }
      - { name: hostId, logical_type: 64비트 정수, required: true }
      - { name: checkOutDate, logical_type: 날짜(KST), required: true }
      - { name: amount, logical_type: 32비트 정수(원), required: true, min: 0 }
      - { name: paidAt, logical_type: 시각(UTC), required: true }
      - { name: commissionRateVersionId, logical_type: 참조, references: CommissionRateVersion.id, required: true, note: "결제 시각 기준 고정(FR13.1)" }
      - { name: commissionRateBasisPoints, logical_type: 정수, required: true, min: 0, max: 9999, note: "그 버전 값의 사본. 이후 바뀌지 않음" }
      - { name: backfilledRefundAmount, logical_type: 32비트 정수(원), required: true, default: 0, min: 0, note: "초기 반영 합산 환불(계약 1.3절)" }
      - { name: origin, logical_type: 열거, allowed_values: [EVENT, BACKFILL, ADMIN], required: true }
      - { name: sourceEventId, logical_type: UUID 문자열(36), required: true, note: "만든 사건. ADMIN은 귀속 확인 건의 사건" }
      - { name: createdBy, logical_type: 문자열, max: 64, required: false, note: "ADMIN일 때 지정한 관리자 sub" }
      - { name: rateAssignedBy, logical_type: 문자열, max: 64, required: false, note: "결제 시각에 유효한 수수료율이 없어 관리자가 버전을 지정했을 때 그 관리자 sub(BR4.2, 사람 결정)" }
      - { name: rateAssignmentReason, logical_type: 문자열, max: 500, required: false, note: "rateAssignedBy가 있으면 필수" }
      - { name: createdAt, logical_type: 시각(UTC), required: true }
    entity_constraints:
      - "backfilledRefundAmount + Σ SourceRefund.refundAmount ≤ amount (BR5.4)"
      - "수정 경로 없음. 추가만 한다(NFR5)"
    indexes:
      - { name: 정산 조회 인덱스, columns: [accommodationId, hostId, checkOutDate], purpose: "U10 find_source_transactions" }
    relationships:
      - { target: CommissionRateVersion (U8), cardinality: "다 : 1", direction: "SourceTransaction → CommissionRateVersion (외래 키)" }
      - { target: SourceRefund, cardinality: "1 : 0..*", direction: "SourceRefund → SourceTransaction" }

  - name: SourceRefund
    description: 환불 기록 단위 원천 환불(ADR-012). 조정 멱등 키는 refundId.
    storage: 표 source_refund
    attributes:
      - { name: id, logical_type: 64비트 정수, required: true, unique: true }
      - { name: refundId, logical_type: 64비트 정수, required: true, unique: true, note: "기존 서비스 환불 기록 ID(PaymentCancel)" }
      - { name: sourceTransactionId, logical_type: 참조, references: SourceTransaction.id, required: true }
      - { name: paymentId, logical_type: 64비트 정수, required: true }
      - { name: reservationId, logical_type: 64비트 정수, required: true }
      - { name: refundAmount, logical_type: 32비트 정수(원), required: true, min: 1 }
      - { name: canceledAt, logical_type: 시각(UTC), required: true }
      - { name: cancelType, logical_type: 문자열, max: 30, required: true, allowed_values: [CUSTOMER_CANCEL] }
      - { name: sourceEventId, logical_type: UUID 문자열(36), required: true, unique: true }
      - { name: createdAt, logical_type: 시각(UTC), required: true }
    indexes: [{ name: 원천 거래 인덱스, columns: [sourceTransactionId], purpose: 누적 환불 합계 }]

  - name: BackfillMarker
    description: 초기 반영 사건을 처리한 예약. 결제가 없던 초기 반영도 남겨 같은 예약의 중복 사건을 알아봅니다(BR7.1, BR7.3).
    storage: 표 backfill_marker
    attributes:
      - { name: reservationId, logical_type: 64비트 정수, required: true, unique: true, note: 기본 키 }
      - { name: eventId, logical_type: UUID 문자열(36), required: true, unique: true }
      - { name: attributionStatus, logical_type: 열거, allowed_values: [CONFIRMED, NEEDS_REVIEW], required: true }
      - { name: hasPayment, logical_type: 참거짓, required: true }
      - { name: fingerprint, logical_type: 문자열(64), required: true, note: "비교할 값(귀속 상태, 결제 값, 체크아웃 날짜, 합산 환불)의 SHA-256. 중복·충돌 판단용" }
      - { name: createdAt, logical_type: 시각(UTC), required: true }

  - name: UnpaidExpiry
    description: 미결제 만료 기록. 원천 거래를 만들지 않음(FR14.4). 대사의 만료 처리 수.
    storage: 표 unpaid_expiry
    attributes:
      - { name: reservationId, logical_type: 64비트 정수, required: true, unique: true, note: 기본 키 }
      - { name: eventId, logical_type: UUID 문자열(36), required: true, unique: true }
      - { name: occurredAt, logical_type: 시각(UTC), required: true }
      - { name: createdAt, logical_type: 시각(UTC), required: true }

  - name: ReservationStatusHistory
    description: 예약 상태 변경 이력(C2 ReservationStatusChanged). 저장만 하고 정산 계산에 쓰지 않음.
    storage: 표 reservation_status_history
    attributes:
      - { name: eventId, logical_type: UUID 문자열(36), required: true, unique: true, note: 기본 키 }
      - { name: reservationId, logical_type: 64비트 정수, required: true }
      - { name: previousStatus, logical_type: 문자열, max: 20, required: false }
      - { name: newStatus, logical_type: 문자열, max: 20, required: true }
      - { name: cause, logical_type: 문자열, max: 30, required: true }
      - { name: occurredAt, logical_type: 시각(UTC), required: true }
    indexes: [{ name: 예약 인덱스, columns: [reservationId], purpose: 이력 조회 }]

  - name: QuarantinedEvent
    description: 반영하지 못한 사건. 형식 오류(MALFORMED), 충돌(CONFLICT), 보류(HELD)를 한 표에 둡니다(계약 1.3·1.4절).
    storage: 표 quarantined_event
    attributes:
      - { name: id, logical_type: 64비트 정수, required: true, unique: true, note: "대리 키. 한 사건이 HELD 뒤 CONFLICT가 되면 행이 둘(BR3.4)" }
      - { name: eventId, logical_type: UUID 문자열(36), required: true, note: "OPEN 행은 사건당 하나" }
      - { name: sequence, logical_type: 64비트 정수, required: true }
      - { name: eventType, logical_type: 문자열, max: 50, required: true }
      - { name: reservationId, logical_type: 64비트 정수, required: false, note: "본문에서 읽을 수 있으면 채움. 보류 판단에 씀" }
      - { name: kind, logical_type: 열거, allowed_values: [MALFORMED, CONFLICT, HELD], required: true, note: "행을 만든 뒤 바꾸지 않음. HELD가 다른 결과가 되면 그 행을 닫고 새 행을 만듦(BR3.4)" }
      - { name: reasonCode, logical_type: 문자열, max: 50, required: true, note: "rules.md BR3~BR7의 사유 코드" }
      - { name: detail, logical_type: 문자열, max: 500, required: false, note: "필드 이름·기존 값과 다른 항목 이름만. 금액·식별자 외 원문 없음" }
      - { name: payload, logical_type: JSON, required: true, note: "재처리용 원본 본문. 아웃박스 행의 사본" }
      - { name: status, logical_type: 열거, allowed_values: [OPEN, RESOLVED, EXCLUDED], required: true }
      - { name: createdAt, logical_type: 시각(UTC), required: true }
      - { name: resolvedAt, logical_type: 시각(UTC), required: false }
      - { name: resolvedBy, logical_type: 문자열, max: 64, required: false, note: "관리자 sub. 자동 해결(HELD)은 'system'" }
      - { name: resolutionReason, logical_type: 문자열, max: 500, required: false }
    indexes:
      - { name: 예약·상태 인덱스, columns: [reservationId, status], purpose: 보류 판단(BR3.2) }
      - { name: 상태 인덱스, columns: [status, kind], purpose: "목록, 대사 미처리" }

  - name: AttributionReview
    description: 귀속 확인 필요 초기 반영 건(FR23.3, 계약 1.2·1.3절).
    storage: 표 attribution_review
    attributes:
      - { name: id, logical_type: 64비트 정수, required: true, unique: true }
      - { name: reservationId, logical_type: 64비트 정수, required: true, unique: true }
      - { name: eventId, logical_type: UUID 문자열(36), required: true, unique: true }
      - { name: checkOutDate, logical_type: 날짜(KST), required: true }
      - { name: issues, logical_type: 문자열 목록, required: true, allowed_values: [MISSING_HOST_LINK, STATUS_MISMATCH, CANCEL_UNCERTAIN, AMOUNT_MISMATCH] }
      - { name: proposed, logical_type: JSON, required: true, note: "사건에 있던 값(비어 있을 수 있음). 참고용" }
      - { name: status, logical_type: 열거, allowed_values: [OPEN, ATTRIBUTED, EXCLUDED], required: true }
      - { name: sourceTransactionId, logical_type: 참조, references: SourceTransaction.id, required: false, note: ATTRIBUTED일 때 }
      - { name: resolvedBy, logical_type: 문자열, max: 64, required: false }
      - { name: resolvedAt, logical_type: 시각(UTC), required: false }
      - { name: resolutionReason, logical_type: 문자열, max: 500, required: false }
      - { name: createdAt, logical_type: 시각(UTC), required: true }
    indexes: [{ name: 상태 인덱스, columns: [status], purpose: "목록, 대사 확인 대기" }]
```

## 요약

| 표 | 무엇 | 쓰는 규칙 |
|---|---|---|
| `ingestion_state` | 확정 위치 | BR1 |
| `outbox_gap` | 대기·만료·해결 빈틈 | BR1 |
| `processed_event` | 읽은 사건과 결과(멱등) | BR2 |
| `source_transaction`, `source_refund` | 원천 거래·환불 | BR4, BR5, BR7, BR8 |
| `unpaid_expiry` | 미결제 만료(정산 제외) | BR6 |
| `reservation_status_history` | 상태 이력(저장만) | BR6 |
| `quarantined_event` | 형식 오류·충돌·보류 | BR3 |
| `backfill_marker` | 초기 반영을 처리한 예약 | BR7 |
| `attribution_review` | 귀속 확인 필요 | BR7, BR8 |

## 물리 타입 (Code Generation이 따름)

- 시각은 U8의 `UtcDateTime`(`datetime(6)`, UTC)을 씁니다. 날짜는 `date`입니다. 금액은 `int`(원, NFR2), ID는 `bigint`, 사건 ID는 `char(36)`입니다.
- 열거는 MySQL `enum`이 아니라 `varchar` + 검사 제약입니다. U8 `commission_rate_version`과 같은 방식이고, 값을 더할 때 Alembic 리비전 하나로 바꿀 수 있습니다.
- 다음 제약을 둡니다.
  - 유일 제약: `processed_event.sequence`, `source_transaction.payment_id`·`reservation_id`, `source_refund.refund_id`·`source_event_id`, `unpaid_expiry.event_id`, `attribution_review.reservation_id`·`event_id`, `backfill_marker.event_id`. `quarantined_event`는 (eventId, OPEN일 때만) 하나 — MySQL에는 부분 유일 인덱스가 없어 생성 열(OPEN일 때 eventId, 아니면 NULL)에 유일 인덱스를 둡니다
  - 외래 키: `source_transaction.commission_rate_version_id` → `commission_rate_version.id`, `source_refund.source_transaction_id` → `source_transaction.id`, `attribution_review.source_transaction_id` → `source_transaction.id`
  - 검사 제약: 금액 ≥ 0(환불 ≥ 1), `backfilled_refund_amount ≤ amount`, `ingestion_state.id = 1`
- 잠금: 수집 실행과 관리자 처리(재처리·제외·귀속 지정·빈틈 확인)는 U8의 이름 잠금 행(`settlement_lock`)에 새 이름 `source_ingestion`을 추가해 같은 잠금으로 직렬화합니다(rules.md BR1.1). 행 추가는 Alembic 리비전으로 합니다(U8 규칙).
- 기존 스키마의 이름은 설정 `SETTLEMENT_SOURCE_SCHEMA`로 받고, 표 이름 앞에 붙여 읽습니다. 같은 서버·같은 계정이며, 읽기 권한 부여는 운영 국면의 일입니다(ADR-002, NFR 단계).
