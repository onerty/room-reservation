# 단위 테스트 안내: U6 u6-reservation-expiry

## 테스트 구성

- **실행기**: 기존 Gradle 시험 구성을 그대로 씁니다.
  - `./gradlew :<모듈>:test`: JUnit 5, Spring Boot Test, Spring Batch Test, 실제 MySQL 격리 스키마
  - 변경 Java 줄 커버리지 검사(`verify.sh`)
- **DB 시험**: `DB_URL`·`P6SPY_DB_URL`이 가리키는 격리 스키마에서 돕니다. `verify.sh`는 `${VERIFY_DB_NAME}`을 만들고 Flyway를 적용한 뒤 시험을 돌리고 지웁니다.
- **스케줄러**: 배치 시험에서는 `yeogi-batch/build.gradle`의 시험 속성으로 꺼져 있습니다. `ReservationExpireSchedulerTest`만 켭니다.
- **시험 클래스**
  - yeogi-batch `batch.reservation`: `ReservationExpireCharacterizationTest`, `ReservationExpiryFlowTest`, `ReservationExpiryConcurrencyTest`, `ReservationExpiryKeysetTest`, `ReservationExpiryFailureInjectionTest`, `ReservationExpireSchedulerTest`, `ReservationExpiryPerformanceTest`
  - yeogi-common: `ReservationExpiredPayloadTest`
  - yeogi-customer: `PaymentFlowTest`(1건 추가)
  - 끝단 간: `SettlementE2eProducerTest` + `settlement-service/tests/e2e/test_skeleton.py`

## 실행 명령 (작업 공간 루트에서, 쓰인 그대로 실행)

1. 배치 시험만(격리 스키마가 준비된 상태, `DB_URL`·`P6SPY_DB_URL`·`DB_USERNAME`·`DB_PASSWORD`를 준 상태에서):

   ```bash
   SPRING_DATA_REDIS_DATABASE=1 ./gradlew :yeogi-batch:test --tests 'com.onerty.yeogi.batch.reservation.*'
   ```

2. 사건 본문 시험:

   ```bash
   ./gradlew :yeogi-common:test --tests '*ReservationExpiredPayloadTest'
   ```

3. 끝단 간 단계만:

   ```bash
   VERIFY_DB_NAME=yeogi_verify_u6 VERIFY_REDIS_DB=1 bash scripts/e2e/run-e2e.sh
   ```

4. 전체 검증(단계 1~3):

   ```bash
   VERIFY_DB_NAME=yeogi_verify_u6 BASELINE_PORT_OFFSET=10 VERIFY_REDIS_DB=1 ./scripts/verify.sh
   ```

5. 기준선 키트(같은 격리 값, `BASELINE_REDIS_DB=1`): reset → start-apps → run-scenarios → run-batch → stop-apps를 세 번 연속 돌리고, 그다음 `compare.sh`

## 커버리지 목표

- 변경한 Java 줄 커버리지는 `verify.sh` 검사 하한(80%)을 넘어야 합니다. `ReservationExpiry`, `ReservationExpireTasklet`, `ExpiryTargetQuery`, `ReservationExpireScheduler`, `LockWaitScope`가 대상입니다.

## 목 객체와 대역

- DB는 대역을 쓰지 않습니다. 잠금, `@Version`, 트랜잭션은 실제 MySQL에서 확인합니다.
- 실패 주입은 `@MockitoSpyBean`으로 `ReservationInventory`·`SettlementEventRecorder`의 한 호출에서 예외를 냅니다(U4·U5 방식). 대역 설정은 트랜잭션 안에서 합니다.
- 시각은 batch 시험 설정의 고정 `Clock`(`@Primary`)으로 정합니다. batch에는 토큰 검증이 없으므로 고정 Clock을 쓸 수 있습니다.
- 경합 순서는 시험 트랜잭션(`TransactionTemplate`)과 래치로 고정합니다(scalability-design 2절).

## 테스트 데이터 관리

- 예약·객실·재고는 시험마다 JDBC로 새로 만듭니다. 날짜는 시험마다 겹치지 않게 고르고, 데이터는 격리 스키마와 함께 지워집니다.
- 생성·수정 시각은 JDBC로 직접 정해 기준 시각과의 경계를 만듭니다.

## 구성 요소별 시험 수 (Standard 전략: 구성 요소당 5~8개)

| 구성 요소 | 시험 파일 | 대략 수 |
|---|---|---|
| 특성(변경 전·후) | `ReservationExpireCharacterizationTest` | 4 |
| 건별 만료·실행 | `ReservationExpiryFlowTest` | 8 |
| 동시성·잠금 | `ReservationExpiryConcurrencyTest` | 5 |
| 키셋 | `ReservationExpiryKeysetTest` | 4 |
| 실패 주입 | `ReservationExpiryFailureInjectionTest` | 4 |
| 스케줄러 | `ReservationExpireSchedulerTest` | 2 |
| 성능 | `ReservationExpiryPerformanceTest` | 1 |
| 사건 본문 | `ReservationExpiredPayloadTest` | 2 |
| 고객 결제 | `PaymentFlowTest`(추가) | 1 |
| 끝단 간 | `test_skeleton.py`(추가) | 1 |
