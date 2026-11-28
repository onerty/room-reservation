# 코드 요약: U2 u2-settlement-outbox

## 만든 것

정산 아웃박스 표 `settlement_event`(Flyway V3)와, 호출한 쪽 트랜잭션 안에서 정산 사건을 기록·조회하는 yeogi-common 라이브러리입니다.
U4~U7은 `SettlementEventRecorder.record(...)`로 사건을 기록하고, 정산 서비스(U9)는 표를 직접 읽습니다(계약 C1·C3).

- 위치: `yeogi-common`, 패키지 `com.onerty.yeogi.common.settlement.outbox`
- 기술: Java 17, Spring Boot 3.4.3, Spring JDBC(`NamedParameterJdbcTemplate`), Jackson(전용 `JsonMapper`), Flyway. 새 의존성은 없습니다.

## 파일

### 새로 만듦

- 마이그레이션: `yeogi-migration/src/main/resources/db/migration/V3__settlement_event.sql`
- 라이브러리(`yeogi-common/src/main/java/com/onerty/yeogi/common/settlement/outbox/`):
  - 공개 인터페이스: `SettlementEventRecorder`, `SettlementEventReader`
  - 열거형과 값 객체: `SettlementEventType`, `AggregateType`, `SettlementEvent`
  - 예외: `InvalidSettlementEventException`
  - 구현: `JdbcSettlementEventStore`, `SettlementEventPayloadWriter`
- 테스트(`yeogi-common/src/test/java/com/onerty/yeogi/common/settlement/outbox/`):
  - DB 없는 테스트: `SettlementEventPayloadWriterTest`, `SettlementEventValidationTest`, `SettlementEventTypeTest`, `SettlementEventApiSurfaceTest`
  - DB 통합 테스트: `SettlementEventStoreIntegrationTest`, `SettlementEventTimeZoneTest`, `SettlementEventRecorderTransactionTest`, `SettlementEventConcurrencyTest`
  - 도우미: `OutboxTestSupport`

### 바꿈

- `yeogi-migration/src/test/.../MigrationTest.java`:
  - V3를 반영해 기대값을 바꿨습니다. 실행 수 3→4, 표 수 22→23, 이력 버전 집합에 3 추가, 기준선 후 실행 수 2→3, 복사 목록에 V3 추가.
  - `settlement_event` 구조 테스트 2건을 추가했습니다.
- `scripts/verify.sh`: `stage_spring`의 Flyway 이력 기대값 두 개에 `3:SQL:1`을 추가했습니다. 다른 줄은 바꾸지 않았습니다.
- `scripts/migration/migration-only-tables.txt`: `settlement_event`를 추가했습니다(JPA 엔티티가 없는 표라 Hibernate 기준 스키마 비교에서 제외).
- `yeogi-common/build.gradle`: `testKst` 필터에 `SettlementEventTimeZoneTest`를 추가했습니다.
- `scripts/coverage/diff-coverage.py`, `scripts/coverage/test-diff-coverage.sh`: 빌드 중에 추가한 변경입니다(사람 승인, 메시지 2e570336). 아래 "계획과 다른 점"을 보세요.

## 주요 구현 결정

- **JPA 대신 JDBC**: 추가만 하는 표라 수정 경로가 없다는 것이 코드에 드러납니다(NFR7.3). 호출한 쪽의 JPA 트랜잭션과 같은 연결을 씁니다.
- **트랜잭션 참여(`MANDATORY`)**: 트랜잭션이 없으면 Spring이 예외를 냅니다. 검증 실패 예외는 런타임 예외라 호출한 쪽 트랜잭션이 rollback-only가 됩니다. 호출한 쪽이 예외를 잡아도 상태 변경만 커밋되지 않는 것을 테스트로 확인했습니다.
- **순번**: DB 자동 증가만 씁니다. 순번을 미리 읽거나 잠그지 않습니다. 동시 기록 테스트에서 나중 트랜잭션이 먼저 커밋하고(약 수 ms), 롤백된 순번이 빈틈으로 남는 것을 확인했습니다(NFR7.2, 계약 1.1절).
- **사건 유형과 집합체 유형**: 계약 C3 의사 시그니처의 문자열 대신 열거형으로 받습니다. 저장 문자열은 UPPER_SNAKE_CASE(`SETTLEMENT_BACKFILLED` 등, 계약 1.2절)입니다.
- **본문 직렬화**: 앱 설정을 물려받지 않는 전용 매퍼를 씁니다. 순간값은 ISO 8601 UTC(`Z`)로 씁니다. 64KiB 상한과 봉투 필드 금지를 검사하고, 실패 메시지에는 값을 넣지 않습니다.
- **시각**: 마이크로초로 버림한 뒤 UTC로 바인딩합니다. UTC JVM과 Asia/Seoul JVM에서 같은 저장값을 확인했습니다.
- **MySQL JSON 정규화**: MySQL은 JSON 값을 저장할 때 표기를 정규화합니다(공백 추가, 키 순서 변경). 그래서 `SettlementEvent.payloadJson`은 기록한 문자열과 글자 단위로 같지 않을 수 있지만, 값은 같습니다. 테스트는 값으로 비교합니다.

## 테스트와 결과

| 명령 | 결과 |
|---|---|
| `./gradlew :yeogi-common:test --tests '...PayloadWriterTest' --tests '...ValidationTest' --tests '...TypeTest' --tests '...ApiSurfaceTest'`(DB 없음, `unit-test-instructions.md` 1번) | 24 통과, 실패 0 |
| `./gradlew :yeogi-migration:test`(임시 격리 스키마 `yeogi_verify_u2`, 빌드 중 확인) | 11 통과, 실패 0 |
| `bash scripts/migration/check-destructive.sh yeogi-migration/src/main/resources/db/migration/*.sql` | 통과(V3 포함) |
| `bash scripts/coverage/test-diff-coverage.sh` | 다섯 고정 테스트 통과 |
| `VERIFY_DB_NAME=yeogi_verify_u2 ./scripts/verify.sh`(MySQL 8.4, `BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`) | **종료 코드 0** |
| 기준선 키트(`BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`: reset → start-apps → run-scenarios → run-batch → stop-apps) | 24 PASS·11 FAIL. 회귀 0건. `verification/baseline-existing-features.md` 판정과 `compare.sh`로 비교함 |

기준선 비교에서 바뀐 항목은 모두 이미 머지된 bugfix의 결과이고, U2와 관계없습니다:
- 개선 CU3b(인증번호 비노출): bugfix #15
- 신규 RD1(앱이 지정한 Redis 사용): bugfix #14
- 문서에만 있는 항목 FL1(BLOCKED)·BA3(NOT TESTED)은 비교에서 빠짐
- 정산 기록 안 기준선 문서 반영은 project.md 규칙에 따라 Main의 문서 PR이 맡습니다

`./scripts/verify.sh` 단계별 결과:

| 단계 | 결과 |
|---|---|
| 파괴적 구문 검사 | 통과 |
| 신규 Flyway 스키마와 Hibernate 기준 스키마 비교 | 일치 |
| 신규 설치와 기존 DB 기준선 경로 비교(`--all-tables`, `settlement_event` 포함) | 일치 |
| Flyway 이력(1, 1.1, 2, 3) | 일치 |
| Gradle `test`(UTC JVM) | 80개, 실패 0 |
| Gradle `testKst`(Asia/Seoul JVM) | 8개, 실패 0(UtcStorageTest 4, SettlementEventTimeZoneTest 4) |
| 변경 Java 줄 커버리지 | 82/84 (97.6%, 하한 80%). 인터페이스 2개는 실행 줄 없음 |
| Python 단계(U8) | 186 통과, 커버리지 97.18% |

요구사항별 개별 테스트(모두 `VERIFY_DB_NAME=yeogi_verify_u2 ./scripts/verify.sh` 안에서 실행):

| 요구사항 | 테스트 | 결과 |
|---|---|---|
| FR4.1, BR1.1, NFR7.1, NFR7.6, NFR7.9 | `SettlementEventRecorderTransactionTest` | 5 통과 |
| NFR7.2, BR2.2 | `SettlementEventConcurrencyTest` | 2 통과 |
| BR2.1, BR2.4, BR4.2, BR4.3 | `SettlementEventStoreIntegrationTest` | 6 통과 |
| NFR7.8, BR2.3(이슈 #3 시간대 조건) | `SettlementEventTimeZoneTest`(UTC JVM과 Asia/Seoul JVM) | 4+4 통과 |
| BR1.4, BR3.1, BR3.2, NFR7.6 | `SettlementEventPayloadWriterTest` | 11 통과 |
| BR1.2~BR1.4, BR4.2, NFR7.5 | `SettlementEventValidationTest` | 8 통과 |
| BR1.2, BR2.1, NFR7.7 | `SettlementEventTypeTest` | 3 통과 |
| NFR7.3, BR4.1 | `SettlementEventApiSurfaceTest`, `check-destructive.sh` | 2 통과, 검사 통과 |
| BR1.3, NFR7.5(DB 제약) | `MigrationTest`(추가 2건 포함) | 11 통과 |

이슈 #3 완료 조건:
- 아웃박스 표가 마이그레이션으로 생성됨: V3, `MigrationTest`
- 호출한 쪽 트랜잭션이 없으면 예외: `recordWithoutTransactionFailsAndStoresNothing`
- 롤백한 트랜잭션의 사건이 남지 않음: `rollbackRemovesBothStateChangeAndEvent`
- `occurred_at`이 실행 환경 시간대와 무관하게 같은 UTC 값: `SettlementEventTimeZoneTest`(test, testKst)
- `./scripts/verify.sh` 통과: 종료 코드 0

## 실행하지 않은 테스트

- 없음. 이 단위의 모든 테스트를 격리 스키마에서 실행했습니다.
- CI: 이 PR(`feature-try-ai-dlc` 대상)에는 build CI가 돌지 않습니다(#28 결정). 관문은 위의 로컬 `verify.sh`와 기준선 키트입니다(cicd-pipeline 3절).

## 계획과 다른 점

- 빌드 중 추가(사람 승인, 메시지 2e570336): 변경 줄 커버리지 검사(`diff-coverage.py`)가 코드 없는 인터페이스에서 멈췄습니다. JaCoCo가 이런 인터페이스를 기록하지 않기 때문입니다.
  - 보완: 컴파일된 클래스 파일이 있으면 "실행 줄 없음"으로 건너뜁니다. 클래스 파일이 없으면 지금처럼 실패합니다.
  - 고정 테스트 2건을 추가했습니다. 계획의 "설계와 다른 점"에도 적었습니다.
- 검증 환경: 이 PC의 앱 계정에는 격리 스키마 생성 권한이 없습니다. 그래서 U8 때 사람이 정한 대로, 검증 실행 때만 셸 환경 변수 `MIGRATION_DB_USERNAME=root`를 줬습니다. 스크립트와 앱 설정에는 넣지 않았습니다.
