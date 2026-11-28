# U2 보안·정합성 설계: 정산 아웃박스 (u2-settlement-outbox)

> 근거 문서: `construction/u2-settlement-outbox/nfr-requirements/security-requirements.md`(NFR7.1~NFR7.9), `tech-stack-decisions.md`, `construction/u2-settlement-outbox/functional-design/`(functional-spec.md, rules.md), `inception/contract-design/contract-summary.md`(1.1절, C1, C3, 5절)
>
> 구성 요소 이름은 `logical-components.md`를 따릅니다.

## 1. 트랜잭션 참여 (NFR7.1, NFR7.9)

- `record`에 `@Transactional(propagation = MANDATORY)`를 붙입니다. 진행 중인 트랜잭션이 없으면 Spring이 메서드에 들어가기 전에 `IllegalTransactionStateException`을 냅니다.
- INSERT는 `NamedParameterJdbcTemplate`으로 합니다. JPA를 쓰는 호출한 쪽 트랜잭션(`JpaTransactionManager`)의 같은 JDBC 연결을 씁니다. 그래서 커밋·롤백이 상태 변경과 하나로 묶입니다.
- 라이브러리는 예외를 잡아 삼키지 않습니다. 검증 실패와 DB 오류 모두 호출한 쪽으로 올라가고, 호출한 쪽 트랜잭션은 롤백됩니다. `MANDATORY` 메서드가 런타임 예외를 내면 Spring이 그 트랜잭션을 rollback-only로 표시합니다. 그래서 호출한 쪽이 예외를 잡더라도 상태 변경만 커밋되는 일이 없습니다.

```text
record(...)
  @Transactional(MANDATORY)      // 트랜잭션 없음 → IllegalTransactionStateException
  validate(args)                 // → InvalidSettlementEventException
  json = payloadWriter.write(p)  // 객체·64KiB·봉투 금지·ISO 8601 Z
  id = UUID.randomUUID()
  jdbc.update(INSERT ..., :named params)   // DataAccessException 그대로 전파
  return id
```

## 2. 순번과 동시성 (NFR7.2)

- INSERT 문에 `sequence`를 넣지 않습니다. DB 자동 증가가 정합니다.
- 기록 전에 순번을 읽거나(SELECT MAX), 표를 잠그거나(LOCK TABLES, SELECT ... FOR UPDATE), 순번 표를 따로 두지 않습니다.
- 생성된 키를 돌려받지 않습니다. 반환값은 eventId뿐입니다(C3). 그래서 생성 키를 얻으려고 추가 질의를 하지 않습니다.
- 테스트: 트랜잭션 A가 기록하고 커밋하기 전에 트랜잭션 B가 기록하고 먼저 커밋합니다. 두 트랜잭션 모두 서로 기다리지 않아야 하고, B의 순번이 A보다 클 수 있습니다(늦은 커밋 재현). A를 롤백하면 A의 순번은 빈틈으로 남습니다.

## 3. 추가만 하는 표 (NFR7.3, NFR7.4)

| 층 | 수단 |
|---|---|
| 공개 인터페이스 | `SettlementEventRecorder`(record), `SettlementEventReader`(find…)뿐. 수정·삭제 메서드 없음. 단위 테스트가 두 인터페이스의 메서드 목록을 확인 |
| SQL | `JdbcSettlementEventStore`에는 INSERT·SELECT 문만 둠(코드 리뷰) |
| 마이그레이션 | 새 Flyway 파일은 CREATE TABLE만 담음. DROP·DELETE·TRUNCATE·REPLACE·RENAME·파괴적 ALTER는 기존 `check-destructive.sh`가 `verify.sh`에서 검사. UPDATE는 이 검사가 잡지 않으므로 코드 리뷰로 확인 |
| DB 권한(운영) | 기존 앱 계정은 이 표에 INSERT·SELECT, 정산 서비스 계정은 SELECT만. 계정·권한 변경은 사람 승인 사항이라 이 단위에서 바꾸지 않음. Infrastructure Design에 목록만 남김 |

## 4. 입력 검증 (NFR7.5)

검증은 저장 전에 `JdbcSettlementEventStore`에서 한 번 하고, DB 제약이 한 번 더 막습니다.

| 항목 | 라이브러리 검사 | DB 제약 |
|---|---|---|
| eventType | null 금지. `SettlementEventType` 열거형으로 받음(BR1.2). 문자열 인자 오버로드는 두지 않음 | NOT NULL, VARCHAR(50) |
| aggregateType | `AggregateType` 열거형(BR1.3) | CHECK IN ('RESERVATION','PAYMENT') |
| aggregateId | 1 이상 | CHECK > 0 |
| occurredAt | null 금지 | NOT NULL |
| payload | null 금지, JSON 객체, 64KiB 이하, 봉투 필드 금지 | NOT NULL, JSON |
| schemaVersion | 항상 1 | CHECK >= 1, DEFAULT 1 |
| 조회 after·limit | after >= 0, 1 <= limit <= 500 | - |

- 계약 C3 의사 시그니처의 `eventType: String, aggregateType: String`은 Java에서 열거형으로 받습니다. 저장 문자열은 열거형이 정합니다. 오타를 컴파일 시점에 막기 위한 것이며, 저장되는 값과 의미는 계약과 같습니다.
- 모든 SQL은 이름 있는 매개변수(`:eventId` 등)로 바인딩합니다. 표 이름 외에 문자열을 이어 붙이지 않습니다.

## 5. 로그와 예외 메시지 (NFR7.6)

- `InvalidSettlementEventException` 메시지는 "어느 항목이 왜 틀렸는지"만 담습니다(예: `payload exceeds 65536 bytes`, `aggregateId must be positive`). 본문 값이나 직렬화된 JSON은 넣지 않습니다.
- `InvalidSettlementEventException`은 `IllegalArgumentException`을 상속한 런타임(unchecked) 예외입니다. 그래서 `MANDATORY` 경계를 지날 때 Spring이 호출한 쪽 트랜잭션을 rollback-only로 표시합니다(1절). 호출한 쪽이 예외를 잡아도 상태 변경만 커밋되지 않습니다. 검사 예외(checked)는 쓰지 않습니다.
- 직렬화 실패(Jackson 예외)는 `InvalidSettlementEventException`으로 바꿉니다. 이때 원래 예외를 원인으로 붙이지 않습니다. Jackson 메시지에 값 일부가 들어갈 수 있기 때문입니다.
- 라이브러리는 정상 경로에서 로그를 남기지 않습니다. DB 오류는 그대로 전파만 하고 로그를 남기지 않습니다(호출한 쪽과 기존 예외 처리기가 다룸). 드라이버가 만든 예외 메시지에 바인딩 값이 들어가는지는 드라이버 몫이라 라이브러리에서 고치지 않습니다. 대신 통합 테스트에서 라이브러리가 만든 메시지에 본문 값이 없는지 확인합니다.
- **기존 SQL 로그 설정의 영향(알려진 한계)**:
  - customer·batch 앱은 p6spy로 실행된 SQL을 바인딩 값과 함께 DEBUG 로그에 남깁니다(`spy.properties`, batch `com.p6spy: DEBUG`). 그래서 이 표의 INSERT 본문(금액, 예약·결제 ID)도 그 로그에 나올 수 있습니다.
  - `show-sql: true`는 Hibernate가 만든 SQL만 값 없이 출력하므로, JDBC로 실행하는 이 INSERT와는 관계없습니다.
  - p6spy 설정은 기존 결제·예약 SQL에도 똑같이 적용되는 개발용 설정입니다. 앱 전체의 로그 설정을 바꾸는 것은 이 단위 범위 밖입니다(requirements C4, U2 경계). 그래서 이 단위는 p6spy 설정을 바꾸지 않습니다.
  - 운영 환경에서는 p6spy SQL 로그를 끄는 것을 Infrastructure Design의 운영 메모에 남깁니다.
  - NFR7.6의 범위는 "라이브러리가 남기는 로그와 예외 메시지"로 한정합니다.

## 6. 사건 ID (NFR7.7)

- `UUID.randomUUID()`(SecureRandom 기반 버전 4)로 만들고 `toString()`의 소문자 36자를 저장합니다.
- 유일 인덱스 충돌은 이론적으로만 가능합니다. 생기면 DataAccessException(DuplicateKey)으로 전파되고 트랜잭션 전체가 롤백됩니다. 재시도하지 않습니다.

## 7. 시각 (NFR7.8)

- `occurredAt.truncatedTo(ChronoUnit.MICROS)`를 `LocalDateTime.ofInstant(..., ZoneOffset.UTC)`로 바꿔 바인딩합니다. DB 세션 시간대는 U1 설정(`connectionTimeZone: UTC`, `forceConnectionTimeZoneToSession: true`)으로 UTC입니다.
- 조회할 때는 반대로 `LocalDateTime`을 UTC `Instant`로 바꿉니다.
- 테스트: 기존 `yeogi-common`의 `testKst` 작업(Asia/Seoul JVM)은 지금 `UtcStorageTest`만 실행합니다. 이 작업의 `filter`에 이 단위의 시간대 테스트 클래스를 추가해, UTC JVM(`test`)과 KST JVM(`testKst`)에서 같은 저장값을 확인합니다. 이 빌드 설정 변경은 Code Generation 계획에 넣습니다.
