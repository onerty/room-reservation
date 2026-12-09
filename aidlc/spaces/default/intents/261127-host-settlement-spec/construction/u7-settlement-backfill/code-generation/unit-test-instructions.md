# 단위 테스트 안내: U7 u7-settlement-backfill

## 테스트 구성

- **실행기**: Gradle(JUnit 5, Spring Boot Test, 실제 MySQL 격리 스키마)과 정산 서비스 pytest(실제 MySQL). 새 의존성이 없습니다.
- **배치 시험**: yeogi-batch `batch.backfill` 패키지. 초기 반영은 기본으로 꺼져 있고, 작업을 시험이 직접 실행합니다. 만료 스케줄러는 기존 `build.gradle` 시험 속성으로 꺼져 있습니다.
- **끝단 간**: `SettlementBackfillE2eProducerTest`와 `settlement-service/tests/backfill_e2e`. `scripts/e2e/run-e2e.sh`만 실행합니다.

## 실행 명령 (작업 공간 루트에서, 쓰인 그대로 실행)

1. 배치 시험(격리 스키마가 준비되고 `DB_URL`·`P6SPY_DB_URL`·`DB_USERNAME`·`DB_PASSWORD`를 준 상태):

   ```bash
   SPRING_DATA_REDIS_DATABASE=1 ./gradlew :yeogi-batch:test --tests 'com.onerty.yeogi.batch.backfill.*'
   ```

2. 정산 서비스 시험(정산 격리 스키마가 준비되고 `SETTLEMENT_DB_URL`을 준 상태):

   ```bash
   (cd settlement-service && uv run pytest tests/db/source_ingestion/test_handlers.py tests/db/source_ingestion/test_reconciliation.py --no-cov)
   ```

3. 끝단 간:

   ```bash
   VERIFY_DB_NAME=yeogi_verify_u7 VERIFY_REDIS_DB=1 bash scripts/e2e/run-e2e.sh
   ```

전체 검증(`VERIFY_DB_NAME=yeogi_verify_u7 BASELINE_PORT_OFFSET=10 VERIFY_REDIS_DB=1 ./scripts/verify.sh`)과 기준선 키트는 단위 확인 때 따로 실행합니다.

## 커버리지 목표

- 변경한 Java 줄 커버리지는 `verify.sh` 하한(80%)을 넘어야 합니다. 프로젝트 전체 하한은 `verify.sh` 전체 실행이 확인합니다.

## 목 객체와 대역

- DB는 대역을 쓰지 않습니다. 실패 주입만 `@MockitoSpyBean SettlementEventRecorder`로 합니다.
- `BackfillRestorer`는 순수 로직이라 스프링 없이 시험합니다.

## 테스트 데이터 관리

- 이전 데이터는 JDBC로 직접 넣습니다(API로는 만들 수 없음). 시각 열은 UTC 원시 값입니다.
- 작업 전체를 실행하는 시험은 시험용 T로 2020년 값을 씁니다. 다른 시험의 결제가 대상에 들어오지 않습니다. 시험마다 자기 결제·환불·사건을 지웁니다.
- 실제 개발·운영 DB에는 실행하지 않습니다.

## 구성 요소별 시험 수 (Standard 전략: 구성 요소당 5~8개)

| 구성 요소 | 시험 파일 | 대략 수 |
|---|---|---|
| 판정 | `BackfillRestorerTest` | 14 |
| 건별 처리·대상 | `SettlementBackfillFlowTest` | 9 |
| 작업·전제·로그 | `SettlementBackfillJobTest` | 7 |
| 동시성·잠금 | `SettlementBackfillConcurrencyTest` | 5 |
| 실패 주입 | `SettlementBackfillFailureTest` | 3 |
| 성능 | `SettlementBackfillPerformanceTest` | 1 |
| 절차 조회문 | `SettlementBackfillRunbookTest` | 2 |
| 끝단 간 | `SettlementBackfillE2eProducerTest`, `tests/backfill_e2e` | 1 + 4 |
| U9 | `test_handlers.py`, `test_reconciliation.py` | 5 |
