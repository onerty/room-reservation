# 코드 요약: U5 u5-payment-integrity

## 만든 것

결제·취소를 정합하게 만들었습니다(Bolt B4, 이슈 #8).
단위 범위와 구현 순서는 `inception/units-generation/unit-of-work.md`의 U5 항목(구현 메모 1~10)을 따랐습니다.
- 결제 시도와 확정 결제를 나눴습니다(FR6, ADR-008).
  - 금액 불일치는 결제 시도만 남깁니다.
  - 같은 예약을 정확한 금액으로 다시 결제할 수 있습니다.
- 결제·취소를 각각 한 트랜잭션(READ COMMITTED, 예약 행 잠금, 대기 3초)으로 처리합니다(FR1, BR1, BR2, BR5).
- 취소하면 전액 환불 기록(CUSTOMER_CANCEL), 객실 해제, 재고 반환이 함께 커밋됩니다.
- 결제 생성·수정 시각을 남기고(FR4.2), `PaymentCompleted`·`PaymentRefunded` 사건을 기록합니다(FR4.1, 계약 C2).
- 결제·취소는 고객 토큰이 있어야 합니다. 요청자는 토큰의 회원입니다(FR7.1, C6).
- Flyway V7로 다음을 했습니다(사람 결정 Q1).
  - 결제 시도 표를 만들었습니다.
  - 기존 FAILED·PENDING 결제 행을 이관했습니다.
  - 결제와 환불 기록에 열을 더했습니다.
  - 마이그레이션 뒤 예약에 연결된 PENDING 결제 수를 로그로 남깁니다.
- 실제 결제·취소 사건으로 정산 흐름(U9 수집 → U10 정산서·환불 조정)을 끝단 간 검증에서 다시 확인합니다(BR5.2).

정리하면 다음과 같습니다.
- 위치
  - yeogi-common: 엔티티, 사건 본문, 오류 코드
  - yeogi-customer: 결제 서비스·컨트롤러·보안
  - yeogi-migration: V7, 콜백
  - settlement-service: 질의 한 곳, 끝단 간 시험
- 기술: 기존 Spring Boot 3.4, JPA/Hibernate 6, Flyway, MySQL 8.4입니다. 새 의존성은 없습니다.

## 파일

### 새로 만듦

- yeogi-common
  - `room/PaymentAttempt.java`, `room/enums/PaymentAttemptResult.java`
  - `payment/PaymentCompletedPayload.java`, `payment/PaymentRefundedPayload.java`
- yeogi-customer `payment/`
  - `PayResult.java`
  - `PaymentAttemptRepository.java`, `PaymentCancelRepository.java`
- yeogi-migration
  - `db/migration/V7__payment_attempt.sql`
  - `LegacyPaymentCheck.java`(Flyway `afterMigrate` 콜백)
- 시험
  - yeogi-customer `customer/payment/`: `PaymentTestSupport`, `PaymentCharacterizationTest`, `PaymentFlowTest`, `PaymentAuthorizationTest`, `PaymentConcurrencyTest`, `PaymentLockTimeoutTest`, `PaymentFailureInjectionTest`
  - yeogi-common: `payment/PaymentEventPayloadTest`

### 바꿈

- yeogi-common
  - `room/Payment.java`: `createdAt`·`updatedAt`
  - `room/PaymentCancel.java`: `cancelType`·`createdAt`
  - `exception/ErrorType.java`: p0002(403)·p0003(409)
- yeogi-customer
  - `payment/PaymentService.java`: 다시 씀
  - `payment/PaymentController.java`: `@AuthenticationPrincipal`, 금액 불일치는 커밋 뒤 400 r0003
  - `payment/dto/CancelPaymentRequest.java`: `reason`(선택, 255자 이하)
  - `reservation/ReservationRepository.java`: `findForUpdate`
  - `security/SecurityConfig.java`, `security/JwtAuthenticationFilter.java`: `/api/payment` POST·DELETE 인증
- 시험
  - `ReservationTestFixture`: 결제 시험이 쓰도록 `public`으로 바꿨습니다.
  - `ReservationOwnerTest`: #63 당시 "결제는 인증 없음" 단정을 "토큰 없으면 401"로 바꿨습니다.
  - `SettlementE2eProducerTest`: R4·R5 실제 결제, R5 실제 취소, `fixture2.json`
  - `MigrationTest`: V7 시험 4건과 실행 수·표 수 기대값
  - `ErrorTypeTest`
- settlement-service
  - `source_ingestion/source.py`: `source_backfill_targets`에 결제 상태(COMPLETED·CANCELED) 조건을 더했습니다.
  - `tests/e2e/test_skeleton.py`: 정산서 흐름 시험 2건. 기존 단정은 R1~R3만 보도록 좁혔습니다.
- scripts
  - `verify.sh`: Flyway 이력 기대값에 `7:SQL:1`
  - `migration/post-baseline-entity-tables.txt`: `payment_attempt`
  - `migration/post-baseline-entity-revert.sql`: V7 열 4개
  - `e2e/run-e2e.sh`: Python 끝단 간 최소 건수 5 → 8
  - `baseline/run-scenarios.sh`(아래 "기준선 키트")

### 바꾸지 않음

- 루트 `README.md`, `.env.sample`, `.gitignore`, gradle wrapper 등 사람의 파일
- 만료 배치(yeogi-batch)는 U6 범위입니다. U5는 시험에서 `ReservationLifecycle.expireUnpaid`로 흉내만 냅니다.
- DB 계정·권한. 개발 스키마 `yeogi-v2`

## 주요 구현 결정

- **예약 행만 잠금**
  - `findForUpdate`(JPQL `@Lock(PESSIMISTIC_WRITE)`)는 `reservation` 한 표만 `FOR UPDATE`로 읽습니다(SQL 확인).
  - 시험이 재고·숙소·호스트·회원 행을 다른 트랜잭션에서 잡아 둔 채 결제해도 51ms에 200이었습니다.
- **금액 불일치는 예외가 아니라 결과**
  - `PayResult.amountMismatch()`를 돌려줘 결제 시도를 커밋한 뒤 컨트롤러가 400 r0003을 던집니다.
  - REQUIRES_NEW는 같은 예약 행 잠금과 외래 키 때문에 스스로 기다리므로 쓰지 않았습니다(설계대로).
- **오류 변환은 `try` 안의 flush 뒤 한 곳**
  - 잠금 대기 초과·교착(`LockFailures`)은 409 l0001입니다.
  - 낙관적 잠금 충돌은 409 l0003입니다. Spring·JPA·Hibernate 예외를 원인 사슬에서 찾습니다.
  - `finally`에서 잠금 대기를 되돌리고, 실패하면 연결을 풀에서 뺍니다(U4와 같음).
- **시각**
  - Clock에서 한 번 얻어 마이크로초로 자릅니다.
  - 엔티티에는 JVM 시간대 값을 넣습니다. `hibernate.jdbc.time_zone: UTC`가 저장할 때 UTC로 바꿉니다(U1 방식).
  - 사건 본문·사건 시각·응답 `paidAt`은 같은 순간의 UTC입니다.
- **PENDING 이전 결제(사람 결정 Q1)**
  - 예약에 연결된 PENDING 결제가 있으면 409 p0003입니다.
  - V7 뒤 남은 수는 `migration.legacy_pending_payments count=N`으로 남습니다(0이면 INFO, 1 이상이면 WARN).
  - 검증 격리 스키마(빈 스키마, 기존 DB 경로)에서는 0이었습니다. 개발 스키마 `yeogi-v2`에는 적용하지 않았으므로 그 값은 V7을 적용할 때 로그로 확인합니다. 기존 코드는 PENDING을 만들지 않습니다.

## 계획과 다른 점

- `payment_cancel.cancel_type`은 `enum('CUSTOMER_CANCEL','UNPAID_EXPIRED')`입니다.
  - infrastructure-specification 1.1절은 `enum('CUSTOMER_CANCEL')`이었습니다.
  - 엔티티가 U4의 `CancelType`(값 둘)을 쓰므로 Hibernate 기준 스키마가 두 값이고, `verify.sh` 스키마 비교와 맞추었습니다.
  - U5가 쓰는 값은 CUSTOMER_CANCEL 하나이고, 사건 계약 C2도 그대로입니다.
- 시각 시험은 공용 고정 Clock 빈 대신 비교로 확인합니다.
  - 한 시각이 결제 행·시도·사건 시각·본문·응답에 똑같이 들어가는지 봅니다.
  - UTC 현재 시각과 1분 안인지 봅니다.
  - 고정 Clock 빈은 토큰 검증까지 바꾸기 때문입니다.
  - `testKst` 작업은 yeogi-common에만 있습니다. 이 PC의 고객 시험 JVM이 KST라서, 이중 변환(9시간 어긋남)을 실제로 잡았고 고쳤습니다.
- 버전 충돌(l0003) 시험은 `PaymentLockTimeoutTest`에 있습니다. 결제 트랜잭션 안에서 같은 연결로 예약 버전을 올려 flush 때 충돌을 냅니다.
  - 예약 행을 잠그므로, 실제 운영에서 결제가 l0003을 받는 경로는 거의 없습니다.
  - 기존 만료 배치(잠금 없음)가 늦게 저장하면 배치 쪽이 실패합니다. `PaymentConcurrencyTest`에서 확인합니다.
- 응답 `CreatePaymentResponse`의 결제 ID 필드 이름은 기존대로 `id`입니다(functional-spec 2절의 `paymentId`는 설명용 이름, NFR8.16 형식 유지).
- 취소 사유가 255자를 넘으면 400 `c0001`(요청 형식 오류)입니다. 기존 코드를 다시 씁니다.

## 요구사항별 테스트와 결과

공통 명령(격리 값): `VERIFY_DB_NAME=yeogi_verify_u5 BASELINE_PORT_OFFSET=10 VERIFY_REDIS_DB=1 ./scripts/verify.sh`. 고객 시험은 `customer/payment/` 기준으로 클래스 이름만 적습니다.

| 요구사항 | 테스트 | 결과 |
|---|---|---|
| FR1.2, FR6.2, BR1.5, BR3.2 | `PaymentFlowTest.paymentStoresOneInstantEverywhereAndRecordsCompletedEvent` | 통과 |
| FR6.1, BR1.6, NFR7.53 | `PaymentFlowTest.amountMismatchKeepsOnlyAttemptAndNoPaymentOrEvent`, `rePaymentAfterMismatchLeavesTwoAttemptsAndOnePayment`, `PaymentCharacterizationTest.rePaymentAfterMismatch` | 통과 |
| FR1.1, FR2.1, FR2.2, BR2.1~BR2.4, BR3.3 | `PaymentFlowTest.cancelRecordsFullRefundAndRefundedEventWithRefundId`, `secondCancelIsRejectedAndKeepsOneRefund` | 통과 |
| BR2.5 | `PaymentFlowTest.reasonLongerThan255IsRejectedWithoutChanges`(256자 400, 255자 200) | 통과 |
| FR3.1, FR4.1 | `PaymentFlowTest.payThenCancelLeavesFiveEventsInOrder`(사건 5건 순서) | 통과 |
| FR4.2, BR3.1, NFR7.54 | `PaymentFlowTest.paymentStoresOneInstant…`, `cancelRecordsFullRefund…`(DB·사건·본문·응답 시각 같음, UTC) | 통과 |
| FR7.1, BR1.1, NFR7.46, NFR7.47 | `PaymentAuthorizationTest`(6건: 토큰 없음·잘못된 토큰 401, 남의 예약 결제·취소 403 p0002와 변경 0건, 본문 userId 무시), `ReservationOwnerTest.paymentPathNowRequiresToken` | 통과 |
| BR1.4, BR4.2 | `PaymentFlowTest.linkedLegacyPendingPaymentBlocksPaymentWith409P0003`, `detachedLegacyFailedPaymentAllowsRePaymentOnce` | 통과 |
| BR1.3(스냅샷), 사람 결정 Q2 | `PaymentFlowTest.reservationWithoutAttributionSnapshotIs409R0006` | 통과 |
| BR1.2, BR5.1, NFR3.14 | `PaymentConcurrencyTest.tenConcurrentPaymentsCreateExactlyOnePaymentAndEvent`(200 1건, 409 r0002 9건, 500 없음) | 통과 |
| NFR3.15 | `PaymentConcurrencyTest.twoConcurrentCancelsRefundOnceAndReturnStockOnce` | 통과 |
| NFR3.16 | `PaymentConcurrencyTest.expiryHoldingTheLockFirstMakesWaitingPaymentFailWith409`, `paymentCommittingFirstMakesUnlockedExpiryFailOnVersion` | 통과 |
| NFR8.13 | `PaymentLockTimeoutTest.waitingOnLockedReservationRowIs409L0001AndWaitIsRestored`(3,083ms, 풀 연결 대기 값 복원), `cancelBlockedOnStockRowIs409L0001WithoutPartialStateThenSucceeds`, `paymentLocksOnlyTheReservationRow` | 통과 |
| NFR3.18 | `PaymentLockTimeoutTest.cancelRacingReverseOrderStockLockIsAllOrNothing`(교착 발생 자체는 단정하지 않고 "전부 아니면 전무"를 단정. 이번 실행은 취소 쪽 409 l0001, 변경 0건) | 통과 |
| reliability-design(버전 충돌) | `PaymentLockTimeoutTest.versionConflictAtFlushIs409L0003AndRollsBackEverything` | 통과 |
| NFR3.17 | 코드 검토: 잠금은 DB 행 잠금과 `@Version`만 씀(메모리·Redis 잠금 없음) | 확인 |
| NFR7.51 | `PaymentFailureInjectionTest`: 결제 시도 저장, 상태 전이, 결제 완료 사건 기록 실패 | 통과 |
| NFR7.52 | `PaymentFailureInjectionTest`: 환불 기록 저장, 재고 반환(상태 전이), 환불 사건 기록 실패 | 통과 |
| NFR7.48 | `PaymentAttempt` 열 목록(금액·결과·요청자·시각·이전 상태만) | 확인 |
| NFR7.49 | `PaymentEventPayloadTest`(키 집합이 C2와 같음, 개인정보·봉투 필드 없음) | 통과 |
| NFR7.50 | `PaymentFlowTest.amountMismatchKeeps…`(로그에 금액 없음), 성공 로그 형식 | 통과 |
| NFR8.12 | `PaymentFlowTest.uncontendedPaymentAndCancelRespondWithinTarget`(결제 58ms, 취소 30ms, 목표 1초) | 통과 |
| NFR5.5, BR4.1, BR4.3 | `check-destructive.sh`(verify 단계 1), 결제 시도·환불 기록 삭제 경로 없음 | 통과 |
| NFR7.55 (1)~(5), (8) | `MigrationTest.v7CopiesLegacyAttemptsAndDetachesOnlyFailedRows`, `v7CopySectionIsIdempotent`, `v7CreatesPaymentAttemptWithNamedKeysAndColumnOrder`, `migrationRunLogsRemainingPendingPayments` | 통과 |
| NFR7.56, BR5.2 | `tests/e2e/test_skeleton.py::test_real_payments_become_source_transactions_and_confirmed_statement`, `test_real_refund_becomes_source_refund_and_refund_adjustment` | 통과 |
| NFR8.14, NFR8.16, BR6.1 | `PaymentCharacterizationTest`(변경 전 커밋 869ccbb에서 6/6, 변경 뒤 6/6) | 통과 |
| NFR8.15 | 기준선 키트(아래) | PY2·PY3·PY4 FAIL→PASS, 회귀 0건 |
| NFR8.3, NFR8.4, NFR7.11, NFR7.17, NFR8.8 | U4 요구사항(U5 문서에 참조로만 있음) | 해당 없음 |

### 변경 전 실행(NFR8.14)

- 커밋 `869ccbb`(시험만, 제품 코드 변경 없음)에서 실행했습니다. 시각은 2026-11-28T22:00Z입니다.
- 실행한 명령은 다음과 같습니다.
  1. 격리 스키마 `yeogi_verify_u5_pre`를 만들었습니다.
  2. `./gradlew :yeogi-migration:bootRun`을 실행했습니다.
  3. `SPRING_DATA_REDIS_DATABASE=1 ./gradlew :yeogi-customer:test --tests '*PaymentCharacterizationTest'`를 실행했습니다.
  4. 스키마를 지웠습니다.
- 결과는 6건 통과, 실패 0건입니다.
- 토큰을 쓰도록 고친 기준선 키트(커밋 `919658f`)를 변경 전 앱으로 돌리면 33 PASS · 3 FAIL입니다.
  - PY1 PASS
  - PY2 FAIL: 취소 200이지만 RESERVED|COMPLETED 그대로
  - PY3 FAIL: 재결제 500
  - PY4 FAIL: 토큰 없이 200, 남의 토큰 409 r0002·200
  - 키트 변경만으로는 판정이 바뀌지 않았습니다.

## 전체 실행 결과

| 명령 | 결과 |
|---|---|
| `./scripts/verify.sh`(위 격리 값) | **종료 코드 0** |
| 단계 1 | 마이그레이션 검사 통과, Fresh·기존 DB 경로 스키마 동등, Flyway 이력 1~7 |
| 단계 2 Java | customer 203건(건너뜀 1건은 끝단 간 생산자), common 142건 + `testKst` 14건, migration 24건, admin 23건, host 13건, batch 10건. 실패 0건 |
| 단계 2 커버리지 | 변경 Java 줄 커버리지 90.1%(163/181). `PaymentService` 130/144, `LegacyPaymentCheck` 12/16 |
| 단계 2 Python | 411건 통과, 커버리지 95.45% |
| 단계 3 끝단 간 | 통과(Spring 생산자 1건, Python 8건) |
| 기준선 키트(`BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`) | **36 PASS · 0 FAIL**. `compare.sh` 결과: PY2·PY3·PY4 FAIL→PASS(개선 3건), **회귀 0건** |

끝단 간 측정값은 다음과 같습니다.
- 정산서 생성·확정이 0.05초 걸렸고, 생산자 대기는 30초입니다.
- 확정 지급액은 90,000원입니다(50,000원 2건, 수수료 10%).
- R5 환불 조정은 −45,000원이고, 정산서 합계는 45,000원입니다.
- 처음 읽힘 지연은 최대 567ms입니다.

Step 0에서 최신 `origin/feature-try-ai-dlc`(8a79dde 이후 계약 문서 갱신 포함)를 병합했습니다. 충돌은 없었습니다.

### 기준선 판정 변화(README "기존 서비스 기능 검증 현황" 반영용, Main에 요청)

| 항목 | 이전 | 지금 | 근거 |
|---|---|---|---|
| PY2 결제 취소(환불·재고 반환) | FAIL | PASS | 200, CANCELED·CANCELED, 객실 해제, 재고 1→2, 환불 기록 1건, 재취소 400 |
| PY3 금액 불일치 후 재결제 | FAIL | PASS | 1차 400, 2차 200, RESERVED·COMPLETED |
| PY4 남의 예약 결제·취소 거부 | FAIL | PASS | 토큰 없음 401·401, 다른 고객 403 p0002·403 p0002, 예약 그대로. 항목 이름을 "토큰 없음 401, 다른 고객 403"으로 바꿈 |

## 알려진 한계(범위 밖)

- PG 연동이 없어(AS7) PENDING 이전 결제의 실제 상태를 확인할 수 없습니다. 그 예약은 p0003으로 막고, 15분 뒤 만료 배치가 예약을 풀어 재고가 영구히 묶이지 않습니다(사람에게 보고한 내용).
- 만료 배치의 잠금·`ReservationExpired` 사건은 U6입니다.
- 엔티티 시각은 JVM 시간대 값이고 저장할 때 UTC로 바뀝니다. 서머타임이 있는 시간대에서는 겹치는 지역 시각이 모호할 수 있으므로, 앱은 KST(서머타임 없음)나 UTC JVM으로 운영합니다.

## 코드 리뷰

1차 결과는 READY이고 Minor 4건이 나왔습니다(`reviews/review-01.md`). 네 건 모두 반영했습니다.
- 교착 시험이 교착 발생을 단정하지 않는 점: 시험 이름을 `cancelRacingReverseOrderStockLockIsAllOrNothing`으로 바꾸고, 무엇을 단정하는지 주석에 적었습니다.
- 초기 반영 대상 질의의 결제 상태 조건을 직접 보는 시험이 없던 점: `test_reconciliation.py::test_backfill_and_review_categories`에 FAILED·PENDING 결제 행을 더하고, 대상 수가 1 그대로인지 확인합니다.
- `cancel_type` 두 값이 설계 문서와 어긋난 점: `entities.md`와 infrastructure-specification 1.1절을 실제 DDL에 맞췄습니다.
- 운영 시간대: 위 한계에 적었습니다.
- 계약 문서 반영은 Main에 요청합니다. 기준은 functional-spec 2절입니다.
  - C6 취소 요청의 `reason`
  - 오류 코드 p0002·p0003
- 루트 README "기존 서비스 기능 검증 현황"의 PY2~PY4 반영도 Main에 요청합니다(사람의 파일).
