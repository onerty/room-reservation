# 단위 테스트 안내: U5 u5-payment-integrity

## 테스트 구성

- **실행기**: 기존 Gradle 시험 구성을 그대로 씁니다.
  - `./gradlew :<모듈>:test`: JUnit 5, Spring Boot Test, 실제 MySQL 격리 스키마
  - `testKst`: JVM 시간대 Asia/Seoul로 같은 시험을 다시 돌립니다.
  - 변경 Java 줄 커버리지 검사(`verify.sh`)
- **DB 시험**: `DB_URL`이 가리키는 격리 스키마에서 돕니다. `verify.sh`는 `${VERIFY_DB_NAME}`을 만들고 Flyway를 적용한 뒤 시험을 돌리고 지웁니다.
- **시험 클래스**
  - yeogi-customer `customer.payment`: `PaymentCharacterizationTest`, `PaymentFlowTest`, `PaymentAuthorizationTest`, `PaymentConcurrencyTest`, `PaymentLockTimeoutTest`, `PaymentFailureInjectionTest`
  - yeogi-common: `PaymentEventPayloadTest`
  - yeogi-migration: `MigrationTest`(V7 추가)
  - 끝단 간: `SettlementE2eProducerTest` + `settlement-service/tests/e2e/test_skeleton.py`
- **고객 토큰**: #63 이후의 `ReservationTestFixture`(토큰 발급, 예약 생성)를 다시 씁니다.

## 실행 명령 (작업 공간 루트에서, 쓰인 그대로 실행)

1. 결제 시험만(격리 스키마가 준비된 상태에서):

   ```bash
   SPRING_DATA_REDIS_DATABASE=1 ./gradlew :yeogi-customer:test --tests 'com.onerty.yeogi.customer.payment.*'
   ```

2. 마이그레이션 시험:

   ```bash
   ./gradlew :yeogi-migration:test
   ```

3. 끝단 간 단계만:

   ```bash
   VERIFY_DB_NAME=yeogi_verify_u5 VERIFY_REDIS_DB=1 bash scripts/e2e/run-e2e.sh
   ```

4. 전체 검증(단계 1~3):

   ```bash
   VERIFY_DB_NAME=yeogi_verify_u5 BASELINE_PORT_OFFSET=10 VERIFY_REDIS_DB=1 ./scripts/verify.sh
   ```

5. 기준선 키트(같은 격리 값, `BASELINE_REDIS_DB=1`): reset → start-apps → run-scenarios → run-batch → stop-apps, 그다음 `compare.sh`

## 커버리지 목표

- 변경한 Java 줄 커버리지는 `verify.sh` 검사 하한(80%)을 넘어야 합니다. `PaymentService`·`PaymentController`·V7 관련 코드가 대상입니다.
- 정산 서비스 Python 쪽(U9 질의 한 곳)은 기존 Python 커버리지 하한(80%)을 그대로 지킵니다.

## 목 객체와 대역

- DB는 대역을 쓰지 않습니다. 잠금, `@Version`, 트랜잭션, 외래 키는 실제 MySQL에서 확인합니다.
- 실패 주입은 `@MockitoSpyBean`으로 리포지토리·기록 기능의 한 호출에서 예외를 냅니다(U4 방식). 대역 설정은 트랜잭션 안에서 합니다.
- 시각은 고정 `Clock` 빈(시험 설정)으로 정합니다.
- 경합 순서는 시험 트랜잭션(`TransactionTemplate`)과 래치로 고정합니다(scalability-design 2·3절).

## 테스트 데이터 관리

- 예약은 시험마다 새로 만듭니다(`ReservationTestFixture`). 재고·객실은 시험 준비 데이터로 넣고, 시험이 끝나면 정리합니다(기존 시험과 같은 방식).
- V7 시험은 전용 격리 스키마에 V6까지 적용한 뒤 시험 행을 넣고 V7을 적용합니다.

## 구성 요소별 시험 수 (Standard 전략: 구성 요소당 5~8개)

| 구성 요소 | 시험 파일 | 대략 수 |
|---|---|---|
| 특성(변경 전·후) | `PaymentCharacterizationTest` | 6 |
| 결제·취소 흐름 | `PaymentFlowTest` | 10 |
| 인증 | `PaymentAuthorizationTest` | 6 |
| 동시성 | `PaymentConcurrencyTest` | 4 |
| 잠금·교착 | `PaymentLockTimeoutTest` | 5 |
| 실패 주입 | `PaymentFailureInjectionTest` | 6 |
| 사건 본문 | `PaymentEventPayloadTest` | 3 |
| V7 | `MigrationTest`(추가) | 5 |
| 끝단 간 | `test_skeleton.py`(추가) | 2 |
