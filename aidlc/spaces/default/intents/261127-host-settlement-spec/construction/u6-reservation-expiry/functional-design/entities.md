# U6 엔티티 모델: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서:
> - `inception/units-generation/unit-of-work.md`(U6)
> - `inception/domain-design/decisions.md`(ADR-010, ADR-015)
> - `inception/domain-design/components.md`(ReservationExpiry)
> - `inception/contract-design/contract-summary.md`(C2 ReservationExpired·ReservationStatusChanged, C3)
> - `inception/requirements-analysis/requirements.md`(FR3.1, FR4.1, FR9, FR14.4, NFR3, NFR8)
> - `functional-design-questions.md`(Q1, 사람 결정 2026-11-29, 메시지 aa4f3967)
>
> U6은 표를 새로 만들지 않고 열도 더하지 않습니다(Flyway V8 없음). 쓰는 표와 열은 U4·U5가 이미 만들었습니다.
> 시각은 모두 UTC `DATETIME(6)`입니다(ADR-015). 이 문서는 현 단계에서 정한 도메인 정책과, Code Generation에서 정할 구현 사항을 나눠 적습니다(project.md Corrections).

```yaml
entities:
  - name: Reservation
    description: 만료 대상이자 만료 결과를 담는 예약(U4 소유). U6은 상태 전이만 하고 열을 바꾸지 않습니다.
    storage: 기존 표 reservation
    attributes_used:
      - { name: status, logical_type: 열거, note: "만료 대상은 PENDING. 만료 뒤 CANCELED" }
      - { name: cancelType, logical_type: 열거, note: "만료 뒤 UNPAID_EXPIRED(FR3.1, U4 expireUnpaid가 씀)" }
      - { name: createdAt, logical_type: 시각(UTC), note: "만료 판단 기준(FR9.2). 기존 배치의 updatedAt 기준을 바꿈" }
      - { name: updatedAt, logical_type: 시각(UTC), note: "만료 시 감사 기능이 갱신. U9 대사의 날짜별 만료 수가 이 값을 씀" }
      - { name: version, logical_type: 정수, note: "@Version. 만료가 올림(ADR-010)" }
    relationships:
      - { to: Payment, kind: "0..1", note: "U5 이후 예약에 연결된 결제는 확정 결제(COMPLETED·CANCELED)이거나 V7 이전의 PENDING 행뿐" }

  - name: Payment
    description: 예약에 연결된 결제(U5 소유). U6은 읽기만 하고 바꾸지 않습니다(사람 결정 Q1 A).
    storage: 기존 표 payment
    attributes_used:
      - { name: status, logical_type: 열거, note: "PENDING이면 이전 데이터. 만료해도 그대로 둠. COMPLETED·CANCELED이면 만료하지 않음(BR2.3)" }

  - name: ReservationExpiredEvent
    description: 미결제 만료 사건(계약 C2 ReservationExpired). U2 아웃박스에 만료와 같은 트랜잭션으로 기록합니다.
    storage: 기존 표 settlement_event (U2)
    attributes:
      - { name: eventType, logical_type: 열거, allowed_values: [RESERVATION_EXPIRED] }
      - { name: aggregateType, logical_type: 열거, allowed_values: [RESERVATION] }
      - { name: aggregateId, logical_type: 64비트 정수, note: 예약 ID }
      - { name: occurredAt, logical_type: 시각(UTC), note: "만료 시각 t(Clock 한 번)" }
      - { name: payload.reservationId, logical_type: 64비트 정수, required: true }
      - { name: payload.cancelType, logical_type: 열거, allowed_values: [UNPAID_EXPIRED], required: true }
    entity_constraints:
      - "본문은 C2 두 필드만 씁니다. 회원·금액 정보는 넣지 않습니다."

  - name: ExpiryRun
    description: 만료 실행 한 번의 기록. 새 표는 만들지 않고 기존 Spring Batch 메타데이터(BATCH_JOB_EXECUTION·BATCH_STEP_EXECUTION, V2)에 남깁니다.
    storage: 기존 표 BATCH_* (V2)
    attributes_used:
      - { name: JOB_NAME, note: "ReservationExpireJob(기존 이름 유지, 기준선 BA1)" }
      - { name: STATUS, note: "실행 자체가 끝나면 COMPLETED. 건별 실패가 있어도 COMPLETED" }
      - { name: counts, note: "대상 수·만료 수·건너뜀 수·실패 수(FR9.3 실패 횟수 확인)" }
      - { name: EXIT_MESSAGE, note: "실패한 예약 ID 목록(최대 길이 안에서)" }
```

## 요약

- U6은 스키마를 바꾸지 않습니다. 예약의 상태·취소 유형·버전, 객실·재고(U4 `ReservationInventory`), 아웃박스(U2)를 씁니다.
- 결제와 환불 기록(`payment`, `payment_cancel`)은 만들거나 바꾸지 않습니다. 미결제 만료는 받은 돈이 없으므로 환불도 없습니다(FR14.4, 사람 결정 Q1 A, Main 철회 메시지 ced32bce).
- 실행 기록은 기존 Spring Batch 메타데이터로 남기고, 실패 수와 실패 예약 ID를 거기서 확인합니다.

## ER 보기

```mermaid
erDiagram
    RESERVATION ||--o| PAYMENT : "연결(읽기만)"
    RESERVATION ||--o{ SETTLEMENT_EVENT : "만료·상태 변경 사건"
    RESERVATION ||--o{ ROOM : "만료 시 해제"
    BATCH_JOB_EXECUTION ||--o{ BATCH_STEP_EXECUTION : "실행 기록"
```

<!-- Text fallback: 예약은 결제 0~1건과 연결되지만 U6은 결제를 읽기만 한다. 만료하면 예약에 만료 사건과 상태 변경 사건이 남고, 연결된 객실이 해제된다. 실행 기록은 Spring Batch의 작업 실행과 단계 실행 표에 남는다. -->

## 현 단계에서 정한 것과 Code Generation에서 정할 것

- 정함: 만료 기준(생성 후 15분), 주기(5분), 건별 트랜잭션과 잠금 순서, 결제와의 경합 결과, 이전 PENDING 결제 처리(Q1 A), 확정 결제가 연결된 PENDING 예약은 만료하지 않음, 사건 본문.
- Code Generation에서 정함: 스케줄러 구현(Spring `@Scheduled` 고정 지연 등), 한 번에 읽는 최대 건수의 정확한 값, 실패 ID 목록의 저장 형식, 설정 키 이름.
