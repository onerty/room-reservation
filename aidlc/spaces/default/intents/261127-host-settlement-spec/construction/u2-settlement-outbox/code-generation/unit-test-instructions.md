# 단위 테스트 안내: U2 u2-settlement-outbox

## 테스트 구성

- 실행기: 기존 JUnit 5와 `spring-boot-starter-test`(AssertJ, Mockito)를 씁니다. 새 의존성은 없습니다.
- DB 없는 테스트(직렬화, 검증, 사건 유형, 공개 API 표면): Spring 문맥 없이 실행합니다.
- DB 통합 테스트(기록·조회, 트랜잭션, 동시성, 시간대, 마이그레이션 구조): 실제 MySQL의 격리 스키마가 필요합니다. `yeogi-common` 테스트는 `DB_URL`이 가리키는 스키마에 V3까지 적용돼 있어야 합니다.

## 실행 명령 (작업 공간 루트에서, 쓰인 그대로 실행)

1. DB 없는 단위 테스트(이 단위만):

   ```bash
   ./gradlew :yeogi-common:test --tests 'com.onerty.yeogi.common.settlement.outbox.SettlementEventPayloadWriterTest' --tests 'com.onerty.yeogi.common.settlement.outbox.SettlementEventValidationTest' --tests 'com.onerty.yeogi.common.settlement.outbox.SettlementEventTypeTest' --tests 'com.onerty.yeogi.common.settlement.outbox.SettlementEventApiSurfaceTest'
   ```

   - Gradle 설정상 `yeogi-common` 테스트 작업은 Spring 문맥이 없어도 `DB_URL` 등 환경 변수를 요구하지 않습니다. 위 네 클래스는 DB에 접속하지 않습니다.

2. 이 단위의 전체 테스트(DB 포함, UTC JVM + Asia/Seoul JVM, 마이그레이션 구조): `.env` 또는 환경 변수의 `DB_URL`·`DB_USERNAME`·`DB_PASSWORD`(선택: `MIGRATION_DB_*`)와 격리 이름을 씁니다.

   ```bash
   VERIFY_DB_NAME=yeogi_verify_u2 ./scripts/verify.sh
   ```

   - `verify.sh`가 격리 스키마를 만들고, V1~V3를 적용하고, `./gradlew test`(UTC JVM, 이 단위의 모든 테스트와 `MigrationTest` 포함)와 `:yeogi-common:testKst`(Asia/Seoul JVM, `SettlementEventTimeZoneTest` 포함)를 실행한 뒤 스키마를 지웁니다.
   - 이 명령에는 변경 Java 줄 커버리지 80% 검사가 포함됩니다(아래 커버리지 목표).

## 커버리지 목표

- `feature` 범위 하한: 변경한 Java 줄 커버리지 80%(`verify.sh`의 `diff-coverage.py --threshold 80`, 기준 `origin/feature-try-ai-dlc`). 이 검사는 2번 명령의 마지막 단계이며, Build and Test가 전체 검증에서 다시 확인합니다.
- 1번 명령(DB 없음)만으로는 저장소·트랜잭션 경로가 실행되지 않아 80%에 못 미칩니다. 1번 명령에는 하한을 걸지 않습니다.

## 목 객체와 대역

- DB는 대역을 쓰지 않습니다. 트랜잭션 참여, 자동 증가 순번, CHECK 제약, JSON 타입, 시간대 동작은 실제 MySQL에서만 확인됩니다.
- `SettlementEventValidationTest`만 Mockito의 `NamedParameterJdbcTemplate` 대역을 씁니다. 검증 실패 시 SQL이 실행되지 않음을 확인하는 용도입니다.
- 실제 DB 오류는 읽기 전용 트랜잭션에서 기록해 일으킵니다.

## 테스트 데이터 관리

- 통합 테스트는 트랜잭션을 `TransactionTemplate`으로 직접 열고 커밋·롤백합니다. 테스트 전체를 감싸 롤백하는 `@Transactional`은 쓰지 않습니다.
- 표에 삭제 경로가 없으므로(NFR7.3) 테스트는 행을 지우지 않습니다. 테스트마다 고유한 큰 무작위 aggregateId를 써서 자기 행만 확인합니다. `test`와 `testKst`가 같은 스키마를 써도 서로 간섭하지 않습니다.
- 남은 행(사건, 트랜잭션 테스트의 `payment` 행)은 `verify.sh`가 끝날 때 격리 스키마와 함께 지워집니다.
- `MigrationTest`는 테스트마다 자기 임시 스키마를 만들고 지웁니다(기존 방식).

## 구성 요소별 테스트 수 (Standard 전략: 구성 요소당 5~8개 이상)

| 구성 요소 | 테스트 파일 | 대략 수 |
|---|---|---|
| 본문 직렬화 | `SettlementEventPayloadWriterTest` | 10 |
| 인자 검증 | `SettlementEventValidationTest` | 8 |
| 사건 유형·사건 ID | `SettlementEventTypeTest` | 3 |
| 공개 API 표면 | `SettlementEventApiSurfaceTest` | 1 |
| 저장소(기록·조회) | `SettlementEventStoreIntegrationTest` | 6 |
| 시간대 | `SettlementEventTimeZoneTest` | 4 |
| 트랜잭션 | `SettlementEventRecorderTransactionTest` | 5 |
| 동시성·빈틈 | `SettlementEventConcurrencyTest` | 2 |
| 마이그레이션 구조 | `MigrationTest`(추가분) | 2 |
