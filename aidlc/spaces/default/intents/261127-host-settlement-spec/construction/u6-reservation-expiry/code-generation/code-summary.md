# 코드 요약: U6 u6-reservation-expiry

## 만든 것

미결제 예약 만료 배치를 믿을 수 있게 만들었습니다(Bolt B5, 이슈 #9). 단위 범위와 구현 순서는 `inception/units-generation/unit-of-work.md`의 U6 항목을 따랐습니다.

- 5분 주기 실행(FR9.1, ADR-010)
  - 첫 실행은 기동 러너(날짜별 객실 생성)가 끝난 뒤에 시작합니다.
  - 같은 프로세스 안에서 실행이 겹치지 않습니다.
- 생성 시각 기준 대상 조회(FR9.2)
  - 생성 시각이 없으면 수정 시각으로 판단합니다.
  - (키, ID) 키셋으로 이어 읽으므로, 건너뛴 건이 뒤 대상을 막지 않습니다.
- 예약 한 건마다 독립 트랜잭션(FR9.3)
  - 예약 행 잠금(대기 3초) 뒤 다시 확인하고, U4 `expireUnpaid`와 `ReservationExpired` 사건을 같은 커밋으로 남깁니다.
  - 실패한 건은 다음 실행에서 다시 처리하고, 실행 기록에 수와 실패 ID를 남깁니다.
- 이전 데이터 처리
  - 확정 결제가 연결된 PENDING 예약은 만료하지 않습니다(확인 필요 WARN).
  - 이전 PENDING 결제 행은 그대로 둡니다(사람 결정 Q1 A, 환불 기록 없음).

정리하면 다음과 같습니다.
- 위치: yeogi-common `reservation`(건별 만료), yeogi-batch `reservation`(작업·태스크릿·스케줄러·조회·설정)
- 기술: 기존 Spring Boot 3.4, Spring Batch 5.2, JPA/Hibernate 6, MySQL 8.4. 새 의존성과 스키마 변경(Flyway V8)은 없습니다.

## 파일

### 새로 만듦

- yeogi-common `reservation/`: `ReservationExpiry`, `ExpiryOutcome`, `ReservationExpiredPayload`, `LockWaitScope`
- yeogi-batch `reservation/`: `ReservationExpireTasklet`, `ExpiryTargetQuery`, `ReservationExpireScheduler`, `ReservationExpiryProperties`
- 시험
  - yeogi-batch `batch/reservation/`: `ExpiryFixture`, `ReservationExpireCharacterizationTest`, `ReservationExpiryFlowTest`, `ReservationExpiryConcurrencyTest`, `ReservationExpiryKeysetTest`, `ReservationExpiryFailureInjectionTest`, `ReservationExpireSchedulerTest`, `ReservationExpireSchedulerRetryTest`, `ReservationExpiryPerformanceTest`
  - yeogi-common `reservation/`: `ReservationExpiredPayloadTest`, `ReservationExpiryIntegrationTest`, `LockWaitScopeTest`

### 바꿈

- yeogi-batch
  - `reservation/ReservationExpireJobConfig.java`를 다시 썼습니다. 이전에는 chunk와 재고·객실 직접 갱신이었고, 이제 Tasklet 단계 하나에 리소스 없는 트랜잭션 관리자를 씁니다.
  - `build.gradle`: 시험 작업에 `yeogi.batch.reservation-expiry.enabled=false`
- 시험
  - `room/RoomGenerationJobTest`: 지운 러너의 `@MockitoBean`을 뺐습니다.
  - yeogi-customer `PaymentFlowTest`: 1건 추가(만료 뒤 결제 409 r0002)
  - `SettlementE2eProducerTest`: R6 만료
- settlement-service `tests/e2e/test_skeleton.py`: 만료 시험 1건
- `scripts/e2e/run-e2e.sh`: Python 최소 건수 8 → 9

### 지움

- yeogi-batch `reservation/ReservationExpireJobRunner.java`(기동 시 1회 실행)
- yeogi-batch `reservation/ReservationRepository.java`(이전 작업만 쓰던 조회)

### 바꾸지 않음

- 스키마·Flyway, `verify.sh`, 배치 `application.yaml`
- U4 `ReservationLifecycle`·`ReservationInventory`, U4·U5 잠금 대기 코드
- 정산 서비스 코드
- 사람의 파일(루트 README, `.env.sample` 등)

## 주요 구현 결정

- **건별 트랜잭션의 위치**
  - `ReservationExpiry.expireOne`이 `TransactionTemplate`(REQUIRES_NEW, READ COMMITTED)을 직접 엽니다.
  - 배치 단계에는 `new ResourcelessTransactionManager()`를 넘기고, 빈으로 등록하지 않습니다(Boot JPA 트랜잭션 관리자가 물러나지 않게).
  - 그래서 태스크릿 안의 한 건 실패가 다른 건을 되돌리지 않습니다. 실패 주입 시험(세 건 중 가운데만 실패)이 이를 확인합니다.
- **잠금 범위**
  - 예약 행만 JPQL `PESSIMISTIC_WRITE`로 잠급니다.
  - 회원·숙소·객실 유형·호스트·결제 행을 다른 트랜잭션이 잡아도 만료가 기다리지 않습니다. 시험의 잠금 질의는 예약 표를 조인하지 않습니다.
  - 잠금 순서는 예약 → 재고(날짜 오름차순) → 객실로, U5 결제·취소와 같습니다.
- **시각**
  - 기준 시각은 Clock(UTC) 시작 시각 − 15분이고, JVM 시간대 `LocalDateTime`으로 넘깁니다. Hibernate가 UTC로 바꾸며, U5와 같은 방식입니다.
  - 사건 시각은 Clock 한 번을 마이크로초로 자른 값입니다.
- **스케줄러**
  - `ApplicationReadyEvent` 뒤 스레드 하나짜리 `ThreadPoolTaskScheduler`에 고정 지연으로 등록합니다.
  - `@Scheduled`는 기동 러너와 동시에 돌 수 있어 쓰지 않았습니다(NFR 설계 리뷰 F-1).
  - 실행마다 `runAt`·`seq` 파라미터를 줍니다.
  - 시작에 실패하면 ERROR를 남기고 10초 뒤 한 번 다시 시도합니다.
- **실행 기록**
  - 작업 상태는 늘 COMPLETED입니다(기준선 BA1).
  - 단계 기록: READ = 대상, WRITE = 만료, FILTER = 건너뜀, PROCESS_SKIP = 실패
  - EXIT_MESSAGE: `failedIds=… (total=N)`이고 2,000자에서 자릅니다.

## 계획과 다른 점

- **시간대 시험**
  - 계획은 KST·UTC JVM을 시험 안에서 바꿔 확인하는 것이었습니다.
  - 실행 중에 JVM 기본 시간대를 바꾸면 JDBC 연결이 연결할 때 시간대를 붙잡아 `LocalDate` 변환이 하루 어긋났습니다(재고를 찾지 못함). 그래서 시험은 JVM 시간대를 바꾸지 않고 경계를 확인합니다.
  - 이 PC의 시험 JVM은 KST(Asia/Seoul, 시험 출력으로 확인)이고, CI(GitHub Actions)는 UTC라 두 시간대가 각각 실행됩니다.
- **공통 모듈 시험 추가**
  - `ReservationExpiryIntegrationTest`, `LockWaitScopeTest`(대역), `ReservationExpireSchedulerRetryTest`를 더했습니다.
  - 공통 모듈 구성 요소는 공통 모듈 시험만 커버리지에 잡히기 때문입니다. 첫 `verify.sh` 실행에서 변경 줄 커버리지가 62.9%로 하한 80%를 못 넘었습니다.
  - 스케줄러의 재시도 대기는 시험이 줄일 수 있게 패키지 필드로 두었습니다.
- **주기 시험 방식**
  - 시각 대신 작업 실행 ID로 확인합니다. Spring Batch가 쓰는 시각과 시험 질의의 시간대가 달라 시간 필터가 맞지 않았습니다.
  - 기동 러너가 도는 동안 만료 작업 실행이 하나도 생기지 않는지, 그 뒤 3번 이상 겹치지 않게 실행되는지 봅니다.
- **결제 경합 시험의 흉내**
  - 결제는 batch 시험에서 같은 SQL을 하는 시험 연결로 흉내 냈습니다(scalability-design 2절 그대로).
  - 실제 API 쪽은 U5 `PaymentConcurrencyTest`와 이번 `PaymentFlowTest` 추가 시험이 확인합니다.

## 요구사항별 테스트와 결과

공통 명령(격리 값)은 `VERIFY_DB_NAME=yeogi_verify_u6 BASELINE_PORT_OFFSET=10 VERIFY_REDIS_DB=1 ./scripts/verify.sh`입니다. batch 시험은 `batch/reservation/` 기준으로 클래스 이름만 적습니다.

| 요구사항 | 테스트 | 결과 |
|---|---|---|
| FR9.1, BR1.1, NFR8.21, NFR3.22 | `ReservationExpireSchedulerTest`(기동 러너 중 실행 0건, 뒤에 3번 이상 겹침 없이), `ReservationExpireSchedulerRetryTest`(시작 실패 ERROR·재시도 1번) | 통과 |
| FR9.2, BR1.2, BR4.1, NFR8.19 | `ReservationExpireCharacterizationTest`(생성 시각 기준, 실행마다 새로 조회), `ReservationExpiryKeysetTest` 4건 | 통과 |
| NFR3.21 | `ReservationExpiryKeysetTest.skippedReservationsInFrontDoNotBlockLaterTargets`(페이지 2, 앞에 확인 필요 3건), `sameKeyAcrossPageBoundaryIsNotSkipped` | 통과 |
| FR9.3, BR2.5, NFR7.64 | `ReservationExpiryFailureInjectionTest.oneFailureDoesNotRollBackOthersAndIsRetriedNextRun`, `ReservationExpiryFlowTest.jobRecordsCountsFailedIdsAndLogsWithoutPersonalData`(잠긴 건 실패 → 다음 실행 만료) | 통과 |
| FR3.1, FR4.1, BR2.1, BR3.1, BR3.2 | `ReservationExpiryFlowTest.expiresOneWithStatusAndExpiredEventsAtOneUtcInstant`(사건 2건 순서·본문, UTC, 수정 시각 5초 안) | 통과 |
| NFR7.65 | `ReservationExpiryFlowTest.fifteenMinuteBoundaryIsStrict`(정확히 15분은 남김, 1마이크로초 뒤 만료, KST JVM), `ReservationExpiryKeysetTest.missingCreatedAtFallsBackToUpdatedAt`·`reservationWithoutAnyTimestampIsCountedNotExpired` | 통과 |
| BR2.2, NFR3.19, NFR3.20 | `ReservationExpiryConcurrencyTest`(두 실행 동시 → 만료 1건·건너뜀 1건, 만료 먼저 → 결제는 CANCELED를 봄, 결제 먼저 → 건너뜀·재고 그대로) | 통과 |
| NFR8.18 | `ReservationExpiryConcurrencyTest.paymentInProgressMakesExpiryFailAfterThreeSecondsWithoutChanges`(3,328ms), `expiryLocksOnlyTheReservationRowAmongReadRows`, `ReservationExpiryIntegrationTest`(잠금 대기 복원) | 통과 |
| BR2.3, NFR7.68 | `ReservationExpiryFlowTest.completedPaymentOnPendingReservationNeedsReviewAndChangesNothing`, `ReservationExpiryIntegrationTest.classifiesEveryOutcome` | 통과 |
| BR2.4, NFR7.67, 사람 결정 Q1 A | `ReservationExpiryFlowTest.legacyPendingPaymentIsKeptAndNoRefundIsRecorded`, yeogi-customer `PaymentFlowTest.paymentAfterUnpaidExpiryIs409R0002AndLegacyPendingPaymentIsKept` | 통과 |
| BR2.6 | `ReservationExpiryFlowTest.reservationWithoutAttributionSnapshotIsExpired` | 통과 |
| NFR7.63 | `ReservationExpiryFailureInjectionTest`(재고 반환, 상태 변경 사건, 만료 사건 기록 실패 → 변경 0건) | 통과 |
| NFR7.61, NFR7.69~NFR7.71 | `ReservationExpiryFlowTest.jobRecordsCountsFailedIdsAndLogsWithoutPersonalData`(요약·건별 로그 형식, 금액·회원 없음, 단계 기록 수, EXIT_MESSAGE), `failedIdListIsTruncatedWithTotal` | 통과 |
| NFR7.62 | yeogi-common `ReservationExpiredPayloadTest` | 통과 |
| NFR7.66, FR14.4 | `tests/e2e/test_skeleton.py::test_expiry_becomes_unpaid_expiry_without_source_transaction`(R6 만료 기록 1, 원천 거래 0, 항목 0, 격리 0) | 통과 |
| NFR8.17 | `ReservationExpiryPerformanceTest`(1,000건 2박: **5,923ms**, 목표 60초) | 통과 |
| NFR7.60, NFR5.6 | 코드 검토: 새 비밀값·계정·스키마 없음, 삭제는 코드만 | 확인 |
| NFR8.20 | 기준선 키트 세 번 연속(아래) | BA1·BA2 매번 PASS, 회귀 0건 |
| NFR8.13, NFR7.50 | U5 요구사항(U6 문서에 참조로만 있음) | 해당 없음 |

### 변경 전 실행(NFR8.19)

- 커밋 `4ea83ac`(시험만, 제품 코드 변경 없음), 2026-11-28T23:18Z에 실행했습니다.
- 실행 순서는 다음과 같습니다.
  1. 격리 스키마 `yeogi_verify_u6_pre`를 만들었습니다.
  2. `./gradlew :yeogi-migration:bootRun`을 실행했습니다.
  3. `./gradlew :yeogi-batch:test --tests '*ReservationExpireCharacterizationTest'`를 실행했습니다(`DB_URL`·`P6SPY_DB_URL`·`SPRING_DATA_REDIS_DATABASE=1`·`SPRING_DOCKER_COMPOSE_ENABLED=false`).
  4. 스키마를 지웠습니다.
- 결과는 4건 통과입니다.
- 그때 고정한 이전 동작은 다음과 같습니다.
  - 15분 지난 PENDING은 만료하고 객실·재고를 반환합니다. 다만 `cancel_type`은 비고 사건은 0건이었습니다.
  - 최근·결제된 예약은 남깁니다.
  - 수정 시각 기준이라 생성이 오래돼도 최근 수정된 예약은 남깁니다.
  - 읽기 빈이 기동 때 한 번만 대상을 읽어, 기동 뒤 대상은 작업을 다시 돌려도 처리하지 않았습니다.

## 전체 실행 결과

| 명령 | 결과 |
|---|---|
| `./scripts/verify.sh`(위 격리 값) | **종료 코드 0** |
| 단계 1 | 마이그레이션 검사 통과, Fresh·기존 DB 경로 스키마 동등, Flyway 이력 1~7(변경 없음) |
| 단계 2 Java | batch 40건, common 150건 + `testKst` 14건, customer 204건(건너뜀 1건은 끝단 간 생산자), migration 24건, admin 23건, host 13건. 실패 0건 |
| 단계 2 커버리지 | 변경 Java 줄 커버리지 **97.9%(191/195)**. 첫 실행은 62.9%라 실패했고, 공통 모듈 시험을 더해 고쳤습니다 |
| 단계 2 Python | 411건 통과, 커버리지 95.45% |
| 단계 3 끝단 간 | 통과(Spring 생산자 1건, Python 9건) |
| 기준선 키트 세 번 연속(`BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`) | 매번 **37 PASS · 0 FAIL**, BA1(대상 CANCELED, 객실 해제, 재고 1→2)·BA2 PASS. `compare.sh` 회귀 0건 |

- 기준선 첫 실행에 FL1이 "신규"로 나온 것은 bugfix #83(PR #84)이 키트에 더한 항목이기 때문입니다. U6 변경과 무관합니다.
- 기준선 판정 변화는 없으므로 README 반영 요청도 없습니다.
- Step 0에서 최신 `origin/feature-try-ai-dlc`를 병합했고 충돌은 없었습니다(Main의 docs PR #82·#85, bugfix PR #84 포함).

## 알려진 한계(범위 밖)

- 대상 조회의 `COALESCE(created_at, updated_at)` 조건은 인덱스를 쓰지 못합니다. 지금 규모에서는 문제없고(1,000건 5.9초), 늘면 V8 이후 `(status, created_at)` 인덱스를 검토합니다.
- 만료 시각 셋(만료 사건, U4 상태 변경 사건, 감사 기능의 `updated_at`)은 같은 트랜잭션 안의 서로 다른 순간입니다. KST 자정 직전 만료라면 U9의 날짜별 만료 수 대사가 드물게 하루 어긋날 수 있습니다. 금액에는 영향이 없습니다.
- 실행 기록은 하루 288건씩 쌓입니다. 정리는 범위 밖입니다.
- 확정 결제가 연결된 PENDING 예약(이전 데이터)은 사람이 정리하기 전까지 실행마다 WARN이 한 줄씩 남습니다.
- 기존 배치 설정 `com.p6spy: DEBUG`는 SQL 값을 로그에 씁니다(기존 동작, 바꾸지 않음).

## 코드 리뷰

1차 결과는 READY이고, Major 1건과 Minor 5건이 나왔습니다(`reviews/review-01.md`).
- 고친 것
  - (Major) 스케줄러를 켠 시험 컨텍스트가 캐시에 남아 다른 시험의 PENDING 데이터를 만료할 수 있었습니다. `ReservationExpireSchedulerTest`에 `@DirtiesContext(AFTER_CLASS)`를 붙였습니다.
  - (Minor) 확인 필요 시험 데이터가 공유 검증 스키마에 PENDING으로 남아 다음 실행의 대상을 차지할 수 있었습니다. batch·common 만료 시험이 끝날 때 자기 예약을 닫습니다(`closeLeftovers`).
- 남긴 것(근거)
  - BR3.2 "Clock 한 번"은 만료 사건 기준입니다. 상태 변경 사건 시각은 U4 `ReservationLifecycle`이 자기 Clock으로 따로 얻습니다. U4 시그니처를 바꾸지 않기로 했기 때문이고, U5 결제·취소도 같습니다. 같은 트랜잭션 안의 밀리초 차이입니다.
  - 스케줄러의 "겹치지 않음" 단정은 고정 지연·단일 스레드 구조상 늘 성립합니다. 실질 확인은 "기동 러너 중 실행 0건"입니다.
  - 결제 흉내 시험의 한계와 시간대 시험의 KST·UTC 차이는 "계획과 다른 점"에 적은 대로입니다. 실제 결제 경로는 U5 시험과 `PaymentFlowTest`가 확인합니다.

1차를 다시 받은 결과(표 형식 오류로 판정이 기록되지 않아 같은 회차를 다시 요청)도 READY이고, Minor 4건이 나왔습니다.
- 고친 것
  - 특성 시험도 끝날 때 자기 예약을 닫습니다.
  - `closeLeftovers`가 상태만 바꾸고 객실·재고·`cancel_type`은 그대로 둔다는 점을 주석에 적었습니다(시험 전용 객실 유형이라 영향 없음).
- 남긴 것
  - 배치 시험이 공유 스키마에서 한 번에 하나씩 돈다는 가정은 지금 Gradle 기본값(병렬 실행 없음)에 기댑니다.
  - `LockWaitScope` 복원 실패 경로(연결 제거, 원래 예외에 덧붙임, 원래 예외가 없으면 던짐)는 yeogi-common `LockWaitScopeTest` 4건이 확인합니다.
