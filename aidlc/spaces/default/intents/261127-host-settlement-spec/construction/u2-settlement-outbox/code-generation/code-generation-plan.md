# 코드 생성 계획: U2 u2-settlement-outbox

## Summary

- Builds: 정산 아웃박스 표(Flyway V3)와 yeogi-common의 사건 기록·조회 라이브러리(`SettlementEventRecorder`, `SettlementEventReader`)
- Touches: 새 `V3__settlement_event.sql`, 새 패키지 `yeogi-common/.../common/settlement/outbox/`, `MigrationTest.java`·`verify.sh`의 Flyway 기대값, `migration-only-tables.txt`, `yeogi-common/build.gradle`의 `testKst` 필터
- Tests: JUnit 약 40개(DB 없는 단위 테스트 약 22개, 실제 MySQL 통합 테스트 약 18개: 마이그레이션 구조, 기록·조회, 트랜잭션, 동시성, 시간대)

## 근거

> 근거 문서: `construction/u2-settlement-outbox/functional-design/`(entities.md, rules.md, functional-spec.md), `construction/u2-settlement-outbox/nfr-requirements/`(security-requirements.md, tech-stack-decisions.md), `construction/u2-settlement-outbox/nfr-design/`(security-design.md, logical-components.md), `construction/u2-settlement-outbox/infrastructure-design/cicd-pipeline.md`, `inception/contract-design/contract-summary.md`(1.1절, C1, C2, C3), `inception/units-generation/unit-of-work.md`(U2), `inception/requirements-analysis/requirements.md`(FR4.1, NFR7)
>
> 사용자 스토리 단계는 실행하지 않았으므로, 각 단계는 요구사항(FR4.1, NFR7.x)과 업무 규칙(BR)으로 추적합니다.

## 진행 조건

- 브랜치 `feature-3/u2-settlement-outbox`(최신 `origin/feature-try-ai-dlc` `d3cfe57`에서 생성, U8·#14·#15 포함).
- DB 테스트와 `./scripts/verify.sh`는 격리 스키마로 실행합니다: `VERIFY_DB_NAME=yeogi_verify_u2`, `BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`. 개발 스키마 `yeogi-v2`는 건드리지 않습니다.
- 사람의 파일(`.env.sample`, `.gitignore`, 루트 `README.md`)은 바꾸지 않습니다.

## 단계

### Step 1: 패키지와 공개 타입 골격
- [x] 패키지 `yeogi-common/src/main/java/com/onerty/yeogi/common/settlement/outbox/` 생성
- [x] `SettlementEventType` 열거형: `PAYMENT_COMPLETED`, `PAYMENT_REFUNDED`, `RESERVATION_EXPIRED`, `RESERVATION_STATUS_CHANGED`, `SETTLEMENT_BACKFILLED`(저장 문자열 = 이름) (BR1.2)
- [x] `AggregateType` 열거형: `RESERVATION`, `PAYMENT` (BR1.3)
- [x] `SettlementEvent` 레코드(불변): sequence, eventId(UUID), eventType, schemaVersion, aggregateType, aggregateId, occurredAt(Instant), payloadJson(String) (entities.md)
- [x] `InvalidSettlementEventException extends IllegalArgumentException`(메시지에 본문 값 없음) (NFR7.6, NFR7.9)
- 추적: FR4.1, BR1.2, BR1.3

### Step 2: 테스트 실행기 확인과 단위 범위 명령 기록
- [x] 기존 JUnit 5·spring-boot-starter-test로 `./gradlew :yeogi-common:test --tests 'com.onerty.yeogi.common.settlement.outbox.*'`가 실행되는지 확인(`unit-test-instructions.md`의 명령). DB 없는 테스트는 Spring 문맥 없이 실행
- 추적: 구현 단계 Testing Standards

### Step 3: 데이터 모델과 마이그레이션 - 구현
- [x] 새 파일 `yeogi-migration/src/main/resources/db/migration/V3__settlement_event.sql`: 표 `settlement_event` 생성만(데이터 변경·DROP·UPDATE 없음). 컬럼:
  - `sequence` BIGINT AUTO_INCREMENT PRIMARY KEY (C1, BR2.2)
  - `event_id` CHAR(36) NOT NULL, 유일 인덱스 `uq_settlement_event_event_id` (C1, BR2.1)
  - `event_type` VARCHAR(50) NOT NULL (C1, BR1.2)
  - `schema_version` INT NOT NULL DEFAULT 1, CHECK `chk_settlement_event_schema_version` (>= 1) (C1, BR2.4)
  - `aggregate_type` VARCHAR(30) NOT NULL, CHECK `chk_settlement_event_aggregate_type` (IN ('RESERVATION','PAYMENT')) (C1, BR1.3)
  - `aggregate_id` BIGINT NOT NULL, CHECK `chk_settlement_event_aggregate_id` (> 0) (C1, BR1.3)
  - `occurred_at` DATETIME(6) NOT NULL (C1, BR2.3, ADR-015)
  - `payload` JSON NOT NULL (C1, BR1.4)
  - 인덱스 `idx_settlement_event_aggregate`(aggregate_type, aggregate_id) (C1, BR4.3)
  - 엔진 InnoDB, 문자셋 utf8mb4, 콜레이션 utf8mb4_0900_ai_ci(U1 스키마와 같음)
- [x] `scripts/migration/migration-only-tables.txt`에 `settlement_event` 추가(JPA 엔티티 없음, cicd-pipeline 1절)
- [x] `scripts/verify.sh` `stage_spring`의 Flyway 이력 기대값 두 개에 `\n3:SQL:1` 추가. 다른 줄은 바꾸지 않음 (cicd-pipeline 2절)
- [x] `yeogi-migration/src/test/.../MigrationTest.java` 기대값: 신규 설치 실행 수 3→4, 표 수 22→23, 버전 집합 `('1','1.1','2')`→`('1','1.1','2','3')`·개수 3→4, 기준선 후 실행 수 2→3, `copyMigrations` 목록에 V3 추가 (cicd-pipeline 1절)
- 추적: FR4.1, BR1.3, BR2.1~BR2.4, NFR7.2, NFR7.3, NFR7.5

### Step 4: 데이터 모델 - 테스트 작성·실행
- [x] `MigrationTest`에 테스트 추가: 신규 설치 후 `settlement_event`의 CHECK 제약 3개와 유일 인덱스·집합체 인덱스가 있음, 잘못된 aggregate_type·aggregate_id 0 행 INSERT가 거부됨 (NFR7.5)
- [x] 실행: `./gradlew :yeogi-migration:test`(격리 스키마), `bash scripts/migration/check-destructive.sh yeogi-migration/src/main/resources/db/migration/*.sql`
- 추적: NFR7.3, NFR7.5

### Step 5: 저장소(데이터 접근) - 구현
- [x] `JdbcSettlementEventStore`(`@Component`, 생성자 `NamedParameterJdbcTemplate`): INSERT 1개(sequence 제외, 이름 있는 매개변수), SELECT 2개(`sequence > :after ORDER BY sequence LIMIT :limit`, `aggregate_type = :type AND aggregate_id = :id ORDER BY sequence`). UPDATE·DELETE 문 없음. 시각은 `truncatedTo(MICROS)` 후 UTC `LocalDateTime`으로 바인딩·역변환 (security-design 1·2·7절)
- 추적: BR2.2, BR2.3, BR4.1~BR4.3, NFR7.2, NFR7.3, NFR7.8

### Step 6: 저장소 - 테스트 작성·실행 (실제 MySQL)
- [x] `SettlementEventStoreIntegrationTest`(`@SpringBootTest`, 트랜잭션은 `TransactionTemplate`으로 직접): 기록 후 커밋하면 컬럼 값이 그대로 저장(eventId·유형·버전 1·집합체·시각·payload JSON), `findAfter` 순번 오름차순·limit·after 이후만, `findByAggregate`가 그 집합체만 순번 순서로. 테스트마다 고유한 큰 무작위 aggregateId를 쓰고 행을 지우지 않음 (cicd-pipeline 3절)
- [x] `SettlementEventTimeZoneTest`: KST 경계 시각(`2025-12-31T15:00:00Z` = KST 자정 등)과 나노초 값이 저장 후 UTC·마이크로초 버림 값으로 같게 읽힘 (NFR7.8, 이슈 #3 추가 완료 조건)
- [x] 실행: `./gradlew :yeogi-common:test --tests 'com.onerty.yeogi.common.settlement.outbox.*'`
- 추적: BR2.3, BR4.2, BR4.3, NFR7.8

### Step 7: 업무 로직(검증·직렬화) - 구현
- [x] `SettlementEventPayloadWriter`: `JsonMapper.builder()`로 새로 만든 전용 매퍼(`JavaTimeModule`, `WRITE_DATES_AS_TIMESTAMPS` 끔). 결과가 JSON 객체가 아니면 거부, UTF-8 65,536바이트 초과 거부, 최상위 키 `eventId`·`eventType`·`schemaVersion`·`occurredAt` 거부. Jackson 예외는 원인을 붙이지 않고 `InvalidSettlementEventException`으로 바꿈 (BR1.4, BR3.1, BR3.2, NFR7.6)
- [x] `JdbcSettlementEventStore`의 인자 검증: eventType·aggregateType·occurredAt·payload null 금지, aggregateId ≥ 1, 조회 after ≥ 0, 1 ≤ limit ≤ 500 (BR1.2~BR1.4, BR4.2)
- 추적: BR1.2~BR1.4, BR3.1, BR3.2, BR4.2, NFR7.5, NFR7.6

### Step 8: 업무 로직 - 테스트 작성·실행 (DB 없음)
- [x] `SettlementEventPayloadWriterTest`: Map·레코드 객체 직렬화, Instant → `"…Z"`, LocalDate → `"2026-11-30"`, 배열·문자열·숫자 거부, 65,536바이트 경계(정확히 상한 통과, 1바이트 초과 거부), 봉투 키 4개 각각 거부, 직렬화 불가 객체 → 예외 메시지에 값 없음 (BR1.4, BR3.1, BR3.2, NFR7.6)
- [x] `SettlementEventValidationTest`(저장소를 대역 `NamedParameterJdbcTemplate`으로 생성, DB 미사용): null 인자 4종, aggregateId 0·음수, after −1, limit 0·501 거부, 거부 시 SQL 실행 없음, 메시지에 본문 값 없음 (BR1.2~BR1.4, BR4.2, NFR7.5, NFR7.6)
- [x] `SettlementEventTypeTest`: 저장 문자열 5종이 계약 값과 같음, eventId 형식(36자 소문자, 버전 4)과 기록마다 다름 (BR1.2, BR2.1, NFR7.7)
- [x] 실행: 같은 단위 명령
- 추적: BR1.2~BR1.4, BR2.1, BR3.1, BR3.2, NFR7.5~NFR7.7

### Step 9: 공개 인터페이스(라이브러리 API) - 구현
- [x] `SettlementEventRecorder`: `UUID record(SettlementEventType, AggregateType, long aggregateId, Instant occurredAt, Object payload)` (C3). 구현 메서드에 `@Transactional(propagation = MANDATORY)` (BR1.1, NFR7.1)
- [x] `SettlementEventReader`: `List<SettlementEvent> findAfter(long after, int limit)`, `List<SettlementEvent> findByAggregate(AggregateType, long)`. 구현 메서드에 `@Transactional(readOnly = true, propagation = SUPPORTS)` (BR4.2, BR4.3)
- 추적: FR4.1, BR1.1, BR4.2, BR4.3, NFR7.1, NFR7.9

### Step 10: 공개 인터페이스 - 테스트 작성·실행 (실제 MySQL)
- [x] `SettlementEventRecorderTransactionTest`:
  - 트랜잭션 없이 `record` → `IllegalTransactionStateException`, 저장 0건 (BR1.1)
  - 같은 트랜잭션에서 기존 `Payment` 저장 + 기록 후 롤백 → 두 행 모두 없음. 커밋 → 두 행 모두 있음 (NFR7.1, 이슈 #3 완료 조건)
  - 검증 실패 예외를 호출한 쪽이 잡고 커밋을 시도해도 `UnexpectedRollbackException`, `Payment` 행 없음(rollback-only) (NFR7.9)
  - 실제 DB 오류: 읽기 전용 트랜잭션(`readOnly = true`) 안에서 `record` → MySQL이 쓰기를 거부해 `DataAccessException`이 호출한 쪽으로 전파되고, 저장 0건. 라이브러리가 만든 메시지에 본문 값 없음 (NFR7.6, NFR7.9)
- [x] `SettlementEventConcurrencyTest`: 트랜잭션 A가 기록 후 대기하는 동안 B가 기록·커밋 → B가 A를 기다리지 않음(2초 안에 커밋), A 커밋 뒤 두 순번 모두 존재. A 롤백 시 A의 순번은 빈틈으로 남음 (NFR7.2, BR2.2)
- [x] `SettlementEventApiSurfaceTest`(DB 없음): 두 공개 인터페이스의 메서드 목록이 record·findAfter·findByAggregate뿐(수정·삭제 없음) (NFR7.3, BR4.1)
- [x] 실행: 같은 단위 명령
- 추적: FR4.1, BR1.1, BR2.2, BR4.1, NFR7.1~NFR7.3, NFR7.9

### Step 11: 프런트엔드
- 해당 없음. 화면이 없는 라이브러리입니다(unit-of-work U2 library).

### Step 12: 환경·빌드 구성
- [x] `yeogi-common/build.gradle`의 `testKst` 작업 `filter`에 `com.onerty.yeogi.common.settlement.outbox.SettlementEventTimeZoneTest` 추가. 다른 설정은 그대로 (NFR7.8, cicd-pipeline 1절)
- [x] `.github/workflows/main.yml`은 바꾸지 않음(cicd-pipeline 1절)
- 추적: NFR7.8

### Step 13: 문서와 추적
- [x] `code-summary.md`, `source-manifest.json`, `traceability.json` 작성. 실행하지 않은 테스트와 이유 기록
- [x] `./scripts/verify.sh`(격리 값) 결과와 기준선 키트 결과를 `code-summary.md`에 기록(cicd-pipeline 3절 "이 단위 PR의 관문")
- [x] `construction/github-tracking.md`의 U2 행을 브랜치 `feature-3/u2-settlement-outbox`, 상태 "구현 중"으로 갱신

## 설계와 다른 점

- 계약 C3 의사 시그니처의 `eventType: String, aggregateType: String`은 Java 열거형으로 받습니다. 저장 문자열과 의미는 계약과 같습니다(security-design 4절).
- 생성 키를 돌려받지 않습니다. 반환값은 eventId뿐입니다(C3, security-design 2절).
- 빌드 중 추가(사람 승인, 메시지 2e570336):
  - 대상: `scripts/coverage/diff-coverage.py`와 `scripts/coverage/test-diff-coverage.sh`를 보완합니다.
  - 원인: 코드 없는 인터페이스(`SettlementEventReader`, `SettlementEventRecorder`)는 JaCoCo 보고서에 기록이 없습니다. 그래서 변경 줄 커버리지 검사가 "Missing JaCoCo source"로 멈췄습니다.
  - 보완: 컴파일된 클래스 파일은 있는데 JaCoCo 기록만 없으면 "실행 줄 없음"으로 건너뜁니다. 클래스 파일도 없으면 지금처럼 실패합니다.
  - 고정 테스트 2건을 추가했습니다(클래스 없음 → 실패, 클래스 있음 → 통과).

## Testing Contract

```json
{
  "version": 1,
  "methodology": "test-after",
  "source": "org",
  "ordering": "implement each applicable testable layer, then write and run that layer's tests.",
  "scope": "feature",
  "test_strategy": "standard",
  "project_type": "brownfield",
  "applicable_notes": [
    {
      "layer": "org",
      "text": "We treat tests as a first-class deliverable in every Bolt. The specific\nmethodology (TDD, BDD, ATDD, or classic test-after) is affirmed at\npractices-discovery and recorded in `team.md` under this heading with explicit\n`Methodology` and `Ordering` fields; Code Generation resolves those fields\nindependently from coverage, tooling, and scope notes.\n\nWhen no posture has been affirmed, our default per scope is:\n- **Methodology**: test-after\n- **Ordering**: implement each applicable testable layer, then write and run\n  that layer's tests.\n- `mvp`, `enterprise`, `feature`, `infra` add an 80% line-coverage\n  floor and CI execution before merge.\n- `bugfix`, `security-patch` add a targeted regression for the specific\n  bug/vulnerability and require the existing suite to remain green.\n- `express` uses the Minimal strategy: requirement-driven unit tests (one per\n  requirement, with a happy-path floor per component); existing tests remain\n  green.\n- `poc`, `refactor`, `workshop`, `classic` add no extra new-test floor and require the\n  existing suite to remain green.\n\nThe active `Test Strategy` still applies in every scope and determines test\nvolume/types. Scope floors are additive; they never reduce or replace the\nselected strategy.\n\nBuild and Test verifies defined coverage floors and affirmed quality targets;\nthey may not be weakened to make a step pass.\n\nAffirm a stricter posture in `team.md` if the team commits to one."
    }
  ],
  "obligations": {
    "strategy": "standard",
    "strategy_volume": [
      "Five to eight tests per component.",
      "Unit tests plus integration tests for key boundaries.",
      "Add E2E, performance, or security tests when requirements demand them."
    ],
    "scope_floor": [
      "Meet an 80% line-coverage floor.",
      "Run the selected tests in CI before merge."
    ],
    "combination_rule": "Apply every selected-strategy obligation and every scope-floor obligation; neither replaces the other, and a targeted scope regression may add the narrowest necessary test type beyond the strategy default."
  },
  "plan_profile": {
    "methodology": "test-after",
    "runner_step": "Verify the existing test runner/configuration and record the exact unit-scoped command.",
    "runner_ready_before_first_test": true,
    "testable_layers": [
      "Data model / database behavior",
      "Repository / data access",
      "Business logic",
      "API / endpoint",
      "Frontend behavior"
    ],
    "steps": [
      "Project structure and production configuration skeleton.",
      "Verify the existing test runner/configuration and record the exact unit-scoped command.",
      "Data model / database behavior - implement.",
      "Data model / database behavior - write and run its tests after implementation.",
      "Repository / data access - implement.",
      "Repository / data access - write and run its tests after implementation.",
      "Business logic - implement.",
      "Business logic - write and run its tests after implementation.",
      "API / endpoint - implement.",
      "API / endpoint - write and run its tests after implementation.",
      "Frontend behavior - implement.",
      "Frontend behavior - write and run its tests after implementation.",
      "Environment/build configuration.",
      "Documentation and traceability."
    ]
  },
  "input_sha256": "sha256:7dbde3ca77e9f7ce143c4de857d93985b0a3faecc6a8bc2dd05119b6dc8d9d3a",
  "contract_sha256": "sha256:66787a58114c62b511e9c2dbcb406550f7e2b1015922959e7cc7e93e3abdde1e"
}
```
