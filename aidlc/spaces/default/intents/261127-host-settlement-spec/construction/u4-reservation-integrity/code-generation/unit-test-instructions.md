# 단위 테스트 안내: U4 u4-reservation-integrity

## 테스트 구성

- **실행기**: 기존 JUnit 5와 `spring-boot-starter-test`(AssertJ, Mockito, MockMvc)를 씁니다.
- **DB 없는 테스트**: 숙박 완료 판단, 잠금 실패 판정, 전이 규칙 표는 Spring 문맥 없이 실행합니다.
- **DB 통합 테스트**: 특성, 동시성, 잠금 대기·교착, 생성 흐름, 전이, 마이그레이션은 실제 MySQL 격리 스키마가 필요합니다. InnoDB 행 잠금 동작은 메모리 DB로 재현되지 않기 때문입니다. `DB_URL`이 가리키는 스키마에 V1~V5가 적용되어 있어야 합니다.
- **동시성**: 요청 스레드를 미리 준비한 뒤 `CountDownLatch` 하나로 동시에 출발시킵니다. RS2 시나리오는 10회 되풀이합니다.
- customer `@SpringBootTest`는 U3의 시험용 서명 키(Gradle 작업 `generateTestIdentityKeys`)를 그대로 받습니다.

## 실행 명령 (작업 공간 루트에서, 쓰인 그대로 실행)

1. DB 없는 단위 테스트(이 단위만):

   ```bash
   ./gradlew :yeogi-common:test --tests 'com.onerty.yeogi.common.reservation.*'
   ```

2. 이 단위의 전체 테스트입니다. DB, 기존 앱 테스트, 마이그레이션 구조, 기준선 경로 비교를 포함합니다. `.env` 또는 환경 변수의 `DB_URL`·`DB_USERNAME`·`DB_PASSWORD`(선택: `MIGRATION_DB_*`)를 쓰고, 격리 이름을 줍니다.

   ```bash
   VERIFY_DB_NAME=yeogi_verify_u4 BASELINE_PORT_OFFSET=10 BASELINE_REDIS_DB=1 ./scripts/verify.sh
   ```

   이 명령이 하는 일은 다음과 같습니다.
   - 격리 스키마를 만들고 V1~V5를 적용합니다.
   - Hibernate 기준 스키마와 비교합니다. 기준선 경로에서는 V5 되돌림 뒤 다시 적용합니다.
   - `./gradlew test`와 `testKst`를 실행합니다.
   - 변경 Java 줄 커버리지를 검사합니다.
   - Python 단계를 실행합니다.
   - 마지막으로 스키마를 지웁니다.

3. 변경 전 실행입니다(커밋 A에서 한 번, cicd-pipeline 4절). 격리 스키마 `yeogi_verify_u4_pre`를 만들고 Flyway를 적용한 뒤 실행하고, 끝나면 지웁니다.

   ```bash
   ./gradlew :yeogi-customer:test --tests '*ReservationCharacterizationTest' --tests '*ReservationConcurrencyTest'
   ```

## 커버리지 목표

- `feature` 범위 하한은 변경한 Java 줄 커버리지 80%입니다(`verify.sh`의 `diff-coverage.py --threshold 80`). 2번 명령에서 검사합니다.
- 1번 명령에는 하한을 걸지 않습니다. 재고·생성 흐름은 DB 테스트에서만 실행되기 때문입니다.

## 목 객체와 대역

- 통합 테스트에서는 DB 대역을 쓰지 않습니다.
- 사건 기록 실패 주입에는 `SettlementEventRecorder`를 `@MockitoSpyBean`으로 감싸 예외를 던지게 합니다. 이 방식은 해당 테스트 클래스에서만 씁니다.
- 시각은 고정 `Clock`을 주입합니다. 숙박 완료 판단의 KST 경계와 사건 `occurredAt`에 씁니다.

## 테스트 데이터 관리

- 테스트마다 `ReservationTestFixture`가 고유한 호스트·숙소·객실 유형을 만들고, 테스트마다 다른 숙박 날짜를 씁니다. 그래서 테스트끼리 재고 행이 겹치지 않습니다.
- 행은 지우지 않습니다. `verify.sh`가 끝날 때 격리 스키마와 함께 지워집니다.
- `MigrationTest`는 테스트마다 자기 임시 스키마를 만들고 지웁니다(기존 방식).

## 구성 요소별 테스트 수 (Standard 전략: 구성 요소당 5~8개)

| 구성 요소 | 테스트 파일 | 대략 수 |
|---|---|---|
| 숙박 완료 판단 | `StayCompletionRuleTest` | 6 |
| 잠금 실패 판정 | `LockFailuresTest` | 5 |
| 전이 규칙 | `ReservationStatusChangeTest`, `ReservationLifecycleIntegrationTest` | 4 + 7 |
| 변경 전 특성 | `ReservationCharacterizationTest` | 3 |
| 동시성 | `ReservationConcurrencyTest` | 5 |
| 생성 흐름 | `ReservationCreateFlowTest` | 6 |
| 잠금 대기·교착 | `ReservationLockTimeoutTest` | 2 |
| 마이그레이션 | `MigrationTest`(추가분) | 3 |
