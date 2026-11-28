# U2 엔티티 모델: 정산 아웃박스 (u2-settlement-outbox)

> 근거 문서: `inception/contract-design/contract-summary.md`(1.1절, C1 아웃박스 테이블, C2 정산 사건, C3 기록 라이브러리, 4절 시각 규칙), `inception/domain-design/components.md`(SettlementOutbox), `inception/domain-design/decisions.md`(ADR-003, ADR-009, ADR-015), `inception/units-generation/unit-of-work.md`(U2), `inception/requirements-analysis/requirements.md`(FR4.1, NFR3, NFR5, NFR7)
>
> 이 단위에 배정된 결정은 "아웃박스 테이블의 컬럼 타입·제약·인덱스"입니다(github-tracking.md 구현 단계 실행 기준). 계약 C1이 정한 컬럼과 타입은 그대로 두고, 계약에서 정하지 않은 NOT NULL·검사 제약·인덱스만 이 단계에서 정합니다.

```yaml
entities:
  - name: SettlementEvent
    description: >
      기존 서비스(Spring)의 예약·결제 상태 변경과 초기 반영을 정산 서비스에 전달하는 사건 한 건입니다.
      상태를 바꾸는 쪽의 트랜잭션 안에서 함께 기록되며, 기록 후에는 수정·삭제하지 않습니다.
      예약·결제 상태 이력의 원천이기도 합니다(FR4.1, ADR-003).
    storage: 기존 서비스 스키마의 표 settlement_event (계약 C1)
    attributes:
      - name: sequence
        logical_type: 64비트 정수
        required: true
        unique: true
        constraints: [기본 키, DB가 자동 증가로 발급, 1부터 증가]
        note: 발급 순서는 커밋 순서와 다를 수 있고 롤백된 순번은 빈틈으로 남습니다(계약 1.1절). 소비자는 빈틈 추적으로 읽습니다(U9).
      - name: eventId
        logical_type: UUID 문자열 (36자, 소문자 하이픈 표기)
        required: true
        unique: true
        constraints: [기록 라이브러리가 무작위 UUID(버전 4)로 만듦, 호출한 쪽은 지정하지 않음]
        note: 소비자의 멱등 키입니다(C2 처리 규칙).
      - name: eventType
        logical_type: 문자열
        required: true
        max: 50
        constraints: ["영문 대문자·숫자·밑줄(UPPER_SNAKE_CASE) — 라이브러리가 강제"]
        allowed_values_now: [PAYMENT_COMPLETED, PAYMENT_REFUNDED, RESERVATION_EXPIRED, RESERVATION_STATUS_CHANGED, SETTLEMENT_BACKFILLED]
        note: >
          저장 문자열은 계약 1.2·1.3절이 쓴 `SETTLEMENT_BACKFILLED`와 같은 UPPER_SNAKE_CASE입니다. 계약 C2의 `PaymentCompleted` 등은
          AsyncAPI 메시지 이름이고, 각 메시지의 eventType 값은 위 목록과 1:1로 대응합니다(PaymentCompleted ↔ PAYMENT_COMPLETED 등).
          계약 4절에 따라 사건 유형은 추가할 수 있으므로 DB에서 값 목록을 강제하지 않고, 기록 라이브러리가 알려진 유형 목록으로 검사합니다(BR1.2).
      - name: schemaVersion
        logical_type: 정수
        required: true
        default: 1
        min: 1
      - name: aggregateType
        logical_type: 열거 문자열
        required: true
        max: 30
        allowed_values: [RESERVATION, PAYMENT]
        constraints: [DB 검사 제약으로 값 목록 강제(MySQL 8.0.16 이상에서 동작, 이 프로젝트는 8.4·8.0.41로 검증), 라이브러리도 검사]
      - name: aggregateId
        logical_type: 64비트 정수
        required: true
        min: 1
        constraints: [DB 검사 제약 aggregateId > 0]
        note: 예약 ID 또는 결제 ID입니다. 외래 키는 두지 않습니다(두 종류의 표를 가리키고, 기록이 원천 표의 잠금을 늘리지 않게 함).
      - name: occurredAt
        logical_type: 시각 (UTC, 마이크로초 정밀도)
        required: true
        note: 원천 상태가 바뀐 순간입니다. 호출한 쪽이 주입한 Clock으로 얻은 순간값을 넘기고, 라이브러리는 마이크로초 아래를 버린 뒤 UTC로 저장합니다(ADR-015, BR2.3).
      - name: payload
        logical_type: JSON 객체
        required: true
        constraints: ["DB: JSON 타입이라 올바른 JSON만 저장됨", "라이브러리: 최상위가 객체, 직렬화 후 64KiB 이하, 봉투 필드 이름(eventId, eventType, schemaVersion, occurredAt) 사용 금지"]
        note: 사건 유형별 본문(C2 메시지에서 봉투를 뺀 부분)입니다. 봉투 값은 위 컬럼에만 둡니다(BR3.1).
    entity_constraints:
      - "eventId 유일 (유일 인덱스)"
      - "aggregateType IN (RESERVATION, PAYMENT)"
      - "aggregateId > 0, schemaVersion >= 1"
      - "행은 추가만 합니다. 수정·삭제 경로를 두지 않습니다(NFR5, BR4.1)"
    indexes:
      - name: 기본 키
        columns: [sequence]
        purpose: 소비자의 순번 순서 읽기(sequence > 위치, 최대 500건)와 빈틈 재조회(계약 1.1절)
      - name: 사건 ID 유일 인덱스
        columns: [eventId]
        purpose: 멱등 키 중복 방지
      - name: 집합체 인덱스
        columns: [aggregateType, aggregateId]
        purpose: 예약·결제 한 건의 사건을 순번 순서로 조회(FR4.1). 계약 C1의 인덱스 그대로입니다. InnoDB 보조 인덱스는 기본 키(sequence)를 끝에 포함하므로 순번 정렬도 이 인덱스로 처리됩니다
    relationships:
      - target: Reservation (기존, U4 소유)
        cardinality: "예약 1 : 사건 0..N"
        direction: 사건 → 예약 (aggregateType = RESERVATION일 때 aggregateId, 외래 키 없음)
      - target: Payment (기존, U5 소유)
        cardinality: "결제 1 : 사건 0..N"
        direction: 사건 → 결제 (aggregateType = PAYMENT일 때 aggregateId, 외래 키 없음)
```

## 요약

- 이 단위의 엔티티는 `SettlementEvent` 하나이고, 계약 C1의 `settlement_event` 표에 저장합니다.
- 컬럼 이름, 타입, 인덱스는 계약 C1과 같습니다. 이 단계에서 추가로 정한 것은 다음과 같습니다.
  - `event_id` NOT NULL
  - `aggregate_type`·`aggregate_id`·`schema_version` 검사 제약(DB)
  - 사건 유형 값 형식(UPPER_SNAKE_CASE)과 알려진 유형 목록, 페이로드 크기 상한과 봉투 필드 금지(라이브러리)
- 사건 본문(`payload`)의 필드는 사건 유형마다 계약 C2가 정합니다. 어떤 사건을 언제 기록할지는 호출하는 단위(U4·U5·U6·U7)가 정합니다.

## 이 단계에서 확정한 것과 후속 단계로 넘기는 것

| 항목 | 정한 단계 | 내용 |
|---|---|---|
| 컬럼·타입 | Contract Design (C1) | 그대로 따름 |
| NOT NULL·검사 제약·인덱스 | 이 단계 | 위 YAML |
| 마이그레이션 파일 이름과 위치 | Code Generation | U1 Flyway 모듈의 다음 버전 파일(ADR-009, 계약 4절) |
| DB 계정 권한(기존 서비스 INSERT만, 정산 서비스 SELECT만) | NFR Requirements(보안)·Infrastructure Design | 계약 C1 access |
| 사건 유형별 payload 필드 | 호출 단위(U4~U7) | 계약 C2를 따름 |
