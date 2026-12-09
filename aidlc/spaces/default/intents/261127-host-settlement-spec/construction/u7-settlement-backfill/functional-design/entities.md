# U7 엔티티 모델: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서:
> - `inception/units-generation/unit-of-work.md`(unit-of-work, U7)
> - `inception/units-generation/unit-of-work-story-map.md`(unit-of-work-story-map, FR23.2)
> - `inception/domain-design/components.md`(components, SettlementBackfill), `decisions.md`(ADR-013, ADR-015)
> - `inception/contract-design/contract-summary.md`(contract-summary, C2 SettlementBackfilled, C3, 1.1~1.3절)
> - `inception/requirements-analysis/requirements.md`(requirements, FR23, NFR3, NFR7)
> - `functional-design-questions.md`(Q1 A 메시지 f0d50a75, Q2 A 메시지 f512a11d, Q3 A 메시지 e7000f70, 사람 결정 2026-11-29)
>
> U7은 표와 열을 만들지 않습니다(Flyway V8, Alembic 0005 없음). 예약·결제·환불 행은 읽기만 하고, 아웃박스에 사건만 더합니다.
> 예약의 귀속 열(U4 V5)은 채우지 않습니다. 열은 예약 시점 스냅샷이고(`updatable = false`), 복원한 귀속은 사건에만 담습니다.

```yaml
entities:
  - name: Reservation
    description: 초기 반영 대상 예약(U4 소유). 잠그고 읽기만 합니다.
    storage: 기존 표 reservation
    attributes_used:
      - { name: id, note: "멱등 키, 키셋 순서" }
      - { name: checkOut, logical_type: 날짜, note: "대상 조건(운영 시작 월 1일 이후), 사건의 checkOutDate" }
      - { name: status, logical_type: 열거, note: "결제 상태와 조합 확인(BR3.2)" }
      - { name: totalPrice, logical_type: 정수, note: "결제 금액과 비교(BR3.4)" }
      - { name: "accommodation_id, host_id", note: "예약 시점 스냅샷. 둘 다 있으면 그대로 씀(BR2.1)" }
      - { name: room_type_id, note: "스냅샷이 없을 때 복원 경로의 시작(BR2.2)" }
    relationships:
      - { to: Payment, kind: "0..1", note: "예약당 결제 행 최대 한 건(payment.reservation_id UNIQUE)" }
      - { to: RoomType, kind: "0..1" }

  - name: RoomType / Accommodation / Host
    description: 귀속 복원 경로(예약 → 객실 유형 → 숙소 → 호스트). 읽기만 합니다.
    storage: 기존 표 room_type, accommodation, host

  - name: Payment
    description: 예약의 결제(U5 소유). 읽기만 합니다.
    storage: 기존 표 payment
    attributes_used:
      - { name: status, note: "COMPLETED·CANCELED만 대상. V7의 LEGACY_FAILED는 예약 연결이 없고 LEGACY_PENDING은 PENDING이라 대상이 아님" }
      - { name: paidAt, logical_type: 시각(UTC), note: "운영 시작 시각 T보다 이른 것만" }
      - { name: amount, logical_type: 정수(원) }

  - name: PaymentCancel
    description: 환불 기록(U5 소유). 읽기만 합니다. 결제 한 건에 여러 행이 있을 수 있습니다.
    storage: 기존 표 payment_cancel
    attributes_used:
      - { name: refundAmount, logical_type: 정수(원) }
      - { name: canceledAt, logical_type: 시각(UTC), note: "T보다 이른 것만 합산(BR3.5)" }

  - name: SettlementBackfilledEvent
    description: 초기 반영 사건(계약 C2 SettlementBackfilled). U2 아웃박스에 예약마다 한 건만 기록합니다.
    storage: 기존 표 settlement_event (U2)
    attributes:
      - { name: eventType, allowed_values: [SETTLEMENT_BACKFILLED] }
      - { name: aggregateType, allowed_values: [RESERVATION] }
      - { name: aggregateId, logical_type: 64비트 정수, note: "예약 ID" }
      - { name: occurredAt, logical_type: 시각(UTC), note: "그 건을 기록한 Clock 시각" }
      - { name: payload.reservationId, required: true }
      - { name: payload.checkOutDate, required: true }
      - { name: payload.paymentId, note: "대상에는 늘 있음" }
      - { name: payload.amount, note: "AMOUNT_MISMATCH이면 null" }
      - { name: payload.paidAt, note: "대상에는 늘 있음" }
      - { name: payload.canceled, note: "T 전 취소 여부. STATUS_MISMATCH·CANCEL_UNCERTAIN이면 null" }
      - { name: payload.backfilledRefundAmount, note: "T 전 환불 합. 환불이 없으면 0. 확실하지 않으면 null(BR4.2)" }
      - { name: payload.attribution.status, allowed_values: [CONFIRMED, NEEDS_REVIEW], required: true }
      - { name: payload.attribution.accommodationId, note: "찾지 못하면 null" }
      - { name: payload.attribution.hostId, note: "찾지 못하면 null" }
      - { name: payload.attribution.issues, allowed_values: [MISSING_HOST_LINK, STATUS_MISMATCH, CANCEL_UNCERTAIN, AMOUNT_MISMATCH], note: "CONFIRMED이면 빈 목록, NEEDS_REVIEW이면 하나 이상" }
    entity_constraints:
      - "같은 예약의 SETTLEMENT_BACKFILLED는 한 건입니다(BR1.4)."
      - "회원·연락처 정보는 넣지 않습니다."

  - name: BackfillRun
    description: 실행 한 번의 기록. 새 표 없이 기존 Spring Batch 메타데이터(V2)와 요약 로그에 남깁니다.
    storage: 기존 표 BATCH_*
    attributes_used:
      - { name: JOB_NAME, note: "SettlementBackfillJob(새 이름)" }
      - { name: STATUS, note: "전제 확인 실패나 건별 실패가 있으면 FAILED(BR5.2)" }
      - { name: counts, note: "읽음, 확정(귀속 출처별), 확인 필요(귀속 출처별·사유별), 이미 반영, 결제 사건 있음, 대상 아님, 실패" }
```

## 요약

- 쓰는 곳은 `settlement_event` 추가와 Spring Batch 실행 기록뿐입니다.
- 사람 결정 Q2 A에 따라 U9의 읽기 질의 하나와 환불 검사 하나를 함께 바꿉니다. U9 표는 바뀌지 않습니다.

## ER 보기

```mermaid
erDiagram
    RESERVATION ||--o| PAYMENT : "결제"
    PAYMENT ||--o{ PAYMENT_CANCEL : "환불 기록"
    RESERVATION }o--o| ROOM_TYPE : "객실 유형"
    ROOM_TYPE }o--o| ACCOMMODATION : "숙소"
    ACCOMMODATION }o--o| HOST : "호스트"
    RESERVATION ||--o| SETTLEMENT_EVENT : "초기 반영 사건 0~1건"
    PAYMENT ||--o{ SETTLEMENT_EVENT : "결제·환불 사건"
```

<!-- Text fallback: 예약은 결제 0~1건을 갖고 결제는 환불 기록을 여러 건 가질 수 있다. 귀속 복원은 예약, 객실 유형, 숙소, 호스트 순서로 따라간다. 예약마다 초기 반영 사건은 많아야 한 건이고, 결제에는 U5가 기록한 결제·환불 사건이 있을 수 있다. -->

## 현 단계에서 정한 것과 Code Generation에서 정할 것

- 정함: 대상 조건, 귀속 복원(Q1 A), COMPLETED의 확인 필요(Q3 A), 이미 결제 사건이 있는 예약의 제외와 U9 변경(Q2 A), 확인 필요 사유, 비우는 값, 멱등·재시작 방식, 실행 결과 판정.
- Code Generation에서 정함: 클래스 이름, 설정 키의 정확한 이름, 로그 형식, 조회의 JPQL 구현.
