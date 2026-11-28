# U2 기능 명세: 정산 아웃박스 (u2-settlement-outbox)

> 근거 문서: `inception/units-generation/unit-of-work.md`(U2), `inception/contract-design/contract-summary.md`(1.1절, C1, C2, C3, 4절, 5절), `inception/domain-design/components.md`(SettlementOutbox), `inception/domain-design/decisions.md`(ADR-003, ADR-009, ADR-015), `inception/requirements-analysis/requirements.md`(FR4.1, NFR3, NFR5, NFR7)
>
> 엔티티는 `entities.md`, 규칙은 `rules.md`의 YAML이 기준입니다. 이 문서의 4절과 6절은 거기서 파생한 보기입니다.
> 사용자 스토리 단계는 실행하지 않았으므로 요구사항(FR4.1)과 업무 규칙(BR)으로 추적합니다.

## 1. 범위

- 이 단위는 기존 Spring 서비스 쪽 공통 모듈(yeogi-common)의 라이브러리입니다. 정산 사건을 기록하는 수단과 순차 조회를 제공합니다(U2 책임).
- 사건 표 `settlement_event`를 마이그레이션으로 만듭니다(이슈 #3, ADR-009).
- 하지 않는 것
  - 어떤 사건을 언제 기록할지는 정하지 않습니다. 호출하는 단위(U4 예약, U5 결제, U6 만료, U7 초기 반영)가 정합니다.
  - 사건을 읽어 정산에 반영하는 일(빈틈 추적, 대사)은 U9가 합니다.
  - HTTP API는 없습니다. 같은 프로세스 안의 라이브러리 호출만 있습니다(계약 C3).

## 2. 흐름

### WF1. 사건 기록 (C3 record, 호출 단위 → U2)

1. 호출한 쪽은 자기 트랜잭션 안에서 상태를 바꾼 뒤 `record(eventType, aggregateType, aggregateId, occurredAt, payload)`를 부릅니다. `occurredAt`은 호출한 쪽이 주입받은 Clock에서 얻은 순간값입니다(ADR-015).
2. 진행 중인 트랜잭션이 없으면 예외를 내고 끝납니다(BR1.1).
3. 인자를 검사합니다. 사건 유형(BR1.2, 예: `PAYMENT_COMPLETED`), 집합체 유형과 ID(BR1.3), 시각과 본문(BR1.4)을 확인합니다. 하나라도 어기면 잘못된 인자 예외를 냅니다. 유형별 본문 스키마는 검사하지 않습니다(BR1.5, 호출 단위 책임).
4. 본문을 JSON 객체로 직렬화합니다. 시각은 ISO 8601 UTC(Z)로 씁니다(BR3.2). 크기와 봉투 필드 금지를 확인합니다(BR1.4, BR3.1).
5. 사건 ID(UUID)를 만들고(BR2.1), 발생 시각을 마이크로초로 버림합니다(BR2.3). 스키마 버전은 1입니다(BR2.4).
6. 같은 트랜잭션에서 표에 한 행을 추가합니다. 순번은 DB가 발급합니다(BR2.2).
7. 사건 ID를 돌려줍니다.
8. 이후 호출한 쪽 트랜잭션이 커밋되면 사건도 함께 남고, 롤백되면 사건도 남지 않습니다. 저장에 실패하면 예외가 호출한 쪽으로 전파되어 트랜잭션 전체가 롤백됩니다(계약 5절 C3).

```mermaid
sequenceDiagram
  participant C as 호출 단위 (U4~U7)
  participant R as SettlementEventRecorder (U2)
  participant DB as MySQL settlement_event
  C->>C: 트랜잭션 시작, 상태 변경
  C->>R: record(type, aggType, aggId, occurredAt, payload)
  R->>R: 트랜잭션 확인, 인자 검증, 직렬화, UUID 생성
  R->>DB: INSERT (같은 트랜잭션)
  DB-->>R: sequence 발급
  R-->>C: eventId
  C->>C: 커밋(사건 함께 남음) 또는 롤백(사건 없음)
```

텍스트 요약: 호출 단위가 트랜잭션 안에서 record를 부르면, 라이브러리가 검증 후 같은 트랜잭션에 한 행을 넣고 사건 ID를 돌려줍니다. 커밋 여부는 호출한 쪽 트랜잭션이 정합니다.

### WF2. 순차 조회 (Java 쪽 확인·테스트용)

1. `findAfter(after, limit)`를 부릅니다.
2. after가 0 미만이거나 limit이 1~500 밖이면 거부합니다(BR4.2).
3. `sequence > after`인 사건을 순번 오름차순으로 limit건까지 돌려줍니다. 빈틈은 채우지 않습니다.
4. 이 조회는 읽기 전용이며 트랜잭션을 요구하지 않습니다.

### WF3. 집합체별 상태 이력 조회

1. `findByAggregate(aggregateType, aggregateId)`를 부릅니다.
2. 값을 검사합니다(BR1.3).
3. 그 예약 또는 결제의 사건을 순번 오름차순으로 모두 돌려줍니다(BR4.3). 조회는 기록된 사건을 그대로 돌려줍니다.
   - 예약: 변경 전·후 상태와 원인은 `RESERVATION_STATUS_CHANGED` 본문에 있습니다(C2 ReservationStatusChanged).
   - 결제: `PAYMENT_COMPLETED`·`PAYMENT_REFUNDED` 본문에는 무엇이 언제 일어났는지만 있고 전·후 상태 필드는 없습니다. 결제 상태 이력에 필요한 내용은 FR4.1을 함께 맡은 U5가 정합니다.

### WF4. 정산 서비스의 소비 (참고, U9 책임)

- U9는 이 표를 직접 SELECT로 읽습니다(계약 C1, 1.1절). 이 단위는 표의 형식과 "추가만 한다"는 성질을 보장합니다.
- U9는 컬럼(eventId, eventType, schemaVersion, occurredAt)과 payload를 합쳐 C2 메시지로 해석합니다(BR3.1).

## 3. 상태 전이

사건은 상태를 갖지 않습니다. 기록되면 그대로 남습니다(BR4.1). 행 하나의 가능한 결과는 아래 두 가지뿐입니다.

```mermaid
stateDiagram-v2
  [*] --> 기록대기: record 호출(트랜잭션 안)
  기록대기 --> 보존: 호출한 쪽 커밋
  기록대기 --> 없음: 호출한 쪽 롤백 (순번은 빈틈으로 남음)
  보존 --> 보존: 수정·삭제 없음
```

텍스트 요약: record 호출 후 커밋되면 영구 보존되고, 롤백되면 행이 없어지며 그 순번은 빈틈으로 남습니다.

## 4. 엔티티 관계 (entities.md에서 파생)

```mermaid
erDiagram
  RESERVATION ||--o{ SETTLEMENT_EVENT : "aggregateType=RESERVATION"
  PAYMENT ||--o{ SETTLEMENT_EVENT : "aggregateType=PAYMENT"
  SETTLEMENT_EVENT {
    bigint sequence PK
    string eventId UK
    string eventType
    int schemaVersion
    string aggregateType
    bigint aggregateId
    datetime occurredAt
    json payload
  }
```

텍스트 요약: 예약과 결제는 각각 사건을 0개 이상 가집니다. 관계는 aggregateType과 aggregateId로만 이어지며 외래 키는 없습니다.

## 5. 경계 사례와 알려진 한계

| 경우 | 동작 | 근거 |
|---|---|---|
| 트랜잭션 없이 호출 | 예외, 저장 없음 | BR1.1 |
| 읽기 전용 트랜잭션 안에서 호출 | DB가 쓰기를 거부해 예외가 전파됨(호출한 쪽 설정 오류) | BR1.1, 5절 C3 |
| 호출 뒤 호출한 쪽이 롤백 | 사건 없음, 순번 빈틈 | BR2.2, 이슈 #3 완료 조건 |
| 한 트랜잭션에서 여러 사건 기록 | 각각 다른 순번과 사건 ID. 커밋·롤백을 함께 따름 | WF1 |
| 동시에 여러 트랜잭션이 기록 | 서로 기다리지 않음. 순번은 커밋 순서와 다를 수 있음 | BR2.2, 1.1절 |
| 알 수 없는 사건 유형·집합체 유형 | 거부 | BR1.2, BR1.3 |
| 본문이 배열·null·64KiB 초과·봉투 필드 포함 | 거부 | BR1.4, BR3.1 |
| 나노초가 있는 시각 | 마이크로초로 버림 | BR2.3 |
| 실행 환경 시간대가 KST | 저장값은 UTC로 같음 | BR2.3, ADR-015 |
| 같은 내용을 두 번 기록 | 서로 다른 사건 두 건(사건 ID가 다름). 중복 방지는 호출한 쪽과 U9의 업무 키(refundId 등)가 맡음 | BR2.1, C2 처리 규칙 |

## 6. 규칙 요약 (rules.md에서 파생)

| ID | 요약 |
|---|---|
| BR1.1 | 호출한 쪽 트랜잭션 안에서만 기록 |
| BR1.2 | 알려진 사건 유형 5종(UPPER_SNAKE_CASE)만 |
| BR1.3 | 집합체 유형 RESERVATION·PAYMENT, ID > 0 |
| BR1.4 | 시각·본문 필수, 본문은 64KiB 이하 JSON 객체 |
| BR1.5 | 유형별 본문 스키마는 호출 단위 책임 |
| BR2.1 | 사건 ID는 UUID로 생성·반환 |
| BR2.2 | 순번은 DB 발급, 빈틈 허용 |
| BR2.3 | UTC, 마이크로초 버림 |
| BR2.4 | 스키마 버전 1 |
| BR3.1 | 봉투는 컬럼에만 |
| BR3.2 | 본문 시각은 ISO 8601 UTC Z |
| BR4.1 | 수정·삭제 없음 |
| BR4.2 | 순차 조회(최대 500건) |
| BR4.3 | 집합체별 사건 조회 |

## 7. 후속 단계로 넘기는 사항

| 항목 | 단계 |
|---|---|
| DB 계정 권한 분리(기존 서비스 INSERT만, 정산 서비스 SELECT만), 로그에 본문 값 남기지 않기 | NFR Requirements(보안) |
| Java·Spring·JSON 직렬화 도구 선택, 모듈 위치(yeogi-common 패키지) | NFR Requirements(기술 스택) |
| 기록기 구성 요소 나누기(검증, 직렬화, 저장), 트랜잭션 확인 방식 | NFR Design(논리 구성) |
| 마이그레이션 검증과 `verify.sh` 반영, CI | Infrastructure Design(CI/CD), Code Generation |
