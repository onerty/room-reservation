# U2 논리 구성: 정산 아웃박스 (u2-settlement-outbox)

> 근거 문서: `construction/u2-settlement-outbox/nfr-requirements/`(security-requirements.md, tech-stack-decisions.md), `construction/u2-settlement-outbox/functional-design/functional-spec.md`, `inception/contract-design/contract-summary.md`(C1, C3, 5절)
>
> 이 단위에 배정된 NFR Design 범위는 보안과 논리 구성입니다(github-tracking.md 구현 단계 실행 기준). 성능·확장성·신뢰성·관측성 문서는 만들지 않습니다.

## 1. 구성 요소

모두 `yeogi-common`의 패키지 `com.onerty.yeogi.common.settlement.outbox`에 둡니다.

| 구성 요소 | 공개 여부 | 책임 | 근거 |
|---|---|---|---|
| `SettlementEventRecorder` | 공개(인터페이스) | 계약 C3의 `record(...)`. 호출 단위(U4~U7)가 쓰는 유일한 쓰기 입구 | C3, BR1.1 |
| `SettlementEventReader` | 공개(인터페이스) | `findAfter(after, limit)`, `findByAggregate(type, id)`. 읽기 전용 | BR4.2, BR4.3 |
| `SettlementEventType` | 공개(열거형) | 알려진 사건 유형 5종과 저장 문자열(UPPER_SNAKE_CASE) | BR1.2 |
| `AggregateType` | 공개(열거형) | RESERVATION, PAYMENT | BR1.3 |
| `SettlementEvent` | 공개(불변 값 객체) | 조회 결과 한 건(sequence, eventId, eventType, schemaVersion, aggregateType, aggregateId, occurredAt, payload JSON 문자열) | entities.md |
| `InvalidSettlementEventException` | 공개(런타임 예외, `IllegalArgumentException` 상속) | 검증 실패. 메시지에 본문 값 없음 | BR1.2~BR1.4, NFR7.6, NFR7.9 |
| `JdbcSettlementEventStore` | 내부(기본 구현) | 두 인터페이스를 구현. 검증 → 직렬화 → INSERT, 조회 SELECT | NFR7.1, NFR7.2 |
| `SettlementEventPayloadWriter` | 내부 | 라이브러리 전용 ObjectMapper 사본으로 본문을 JSON 객체로 직렬화하고 크기·봉투 필드를 검사 | BR1.4, BR3.1, BR3.2 |

공개 인터페이스에는 수정·삭제 메서드가 없습니다(NFR7.3). 표 이름과 SQL은 `JdbcSettlementEventStore` 안에만 있습니다.

```text
호출 단위(U4~U7) ──record──▶ SettlementEventRecorder ◀─implements─ JdbcSettlementEventStore ──INSERT──▶ settlement_event
                                                          │  uses SettlementEventPayloadWriter
U2 테스트·Java 확인 ─find──▶ SettlementEventReader ◀──────┘                                 ──SELECT──▶ settlement_event
정산 서비스(U9, Python) ──────────────────────────────────────────────────── SELECT(직접) ─▶ settlement_event
```

## 2. 빈 등록과 실행 맥락

- `JdbcSettlementEventStore`는 `@Component`이고, 생성자로 `NamedParameterJdbcTemplate`을 받습니다(ObjectMapper는 아래처럼 라이브러리가 따로 만듦). 네 업무 앱(customer, admin, host, batch)은 `scanBasePackages = com.onerty.yeogi`이고 DataSource가 있어 바로 주입됩니다.
- `yeogi-migration`은 `yeogi-common`에 의존하지 않아 이 빈이 생기지 않습니다(빌드 설정 확인).
- 라이브러리 전용 ObjectMapper는 앱의 ObjectMapper를 주입받지 않습니다. `JsonMapper.builder()`로 새로 만들고 다음을 고정합니다: `JavaTimeModule`, `WRITE_DATES_AS_TIMESTAMPS` 끔, 기본 속성 이름(자바 필드 이름 그대로). `copy()`를 쓰면 앱의 `spring.jackson.*` 설정(속성 이름 규칙, null 포함 여부)을 물려받아 사건 형식이 앱마다 달라질 수 있기 때문입니다. 따라서 생성자는 `NamedParameterJdbcTemplate`만 받습니다.
- `JdbcSettlementEventStore`의 쓰기 메서드에 `@Transactional(propagation = MANDATORY)`를 붙입니다. 읽기 메서드에는 `@Transactional(readOnly = true, propagation = SUPPORTS)`를 붙입니다.

## 3. 실패 영역과 영향 범위

| 실패 | 영향 범위 | 처리 |
|---|---|---|
| 검증 실패 | 그 호출 한 건 | `InvalidSettlementEventException` 전파 → 호출한 쪽 트랜잭션 롤백(호출한 쪽이 처리) |
| 트랜잭션 없음 | 그 호출 | Spring `IllegalTransactionStateException`. 저장 없음 |
| DB 오류(연결, 제약 위반) | 호출한 쪽 트랜잭션 전체 | Spring `DataAccessException` 그대로 전파. 라이브러리는 잡아서 감추지 않음 |
| 읽기 전용 트랜잭션에서 기록 | 그 호출 | DB가 쓰기를 거부해 DataAccessException(호출한 쪽 설정 오류) |

공유 자원은 기존 앱의 DataSource와 커넥션 풀 하나뿐입니다. 기록은 같은 연결에서 INSERT 1건이라 풀을 더 쓰지 않습니다.
