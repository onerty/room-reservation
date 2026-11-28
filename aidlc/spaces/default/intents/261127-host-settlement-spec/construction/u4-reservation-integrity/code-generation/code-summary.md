# 코드 요약: U4 u4-reservation-integrity

## 만든 것

예약 생성 흐름을 고쳤습니다.
- 객실 유형의 숙소·호스트를 예약에 스냅샷으로 저장합니다(FR5.1).
- DB 트랜잭션 하나 안에서 재고 행을 날짜 순으로 배타 잠금하고, 조건부로 재고를 차감하고 객실을 배정합니다. 그래서 동시 예약에서 이중 배정과 음수 재고가 없습니다(FR8).
- 생성 사건(ReservationStatusChanged)을 같은 커밋에 기록합니다(FR4.1).

함께 다음을 만들었습니다.
- U5·U6이 부를 공통 상태 전이 기능(결제 완료, 고객 취소, 미결제 만료)과 취소 유형(FR3.1)
- 숙박 완료 판단 규칙(FR3.2)
- `reservation` 열 3개를 추가하는 Flyway V5

정리하면 다음과 같습니다.
- 위치: yeogi-common `com.onerty.yeogi.common.reservation`(새 패키지)와 `room`, yeogi-customer `reservation.ReservationService`, yeogi-migration V5
- 기술: Java 17, Spring Boot 3.4.3, JPA(Hibernate)와 네이티브 조건부 UPDATE, MySQL InnoDB 행 잠금. 새 의존성은 없습니다.

## 파일

### 새로 만듦

- 마이그레이션: `V5__reservation_attribution_cancel_type.sql`(ALTER TABLE ADD만)
- 공통(`yeogi-common/.../common/reservation/`):
  - `ReservationInventory`: 재고 행 잠금, 객실 선택, 조건부 배정·차감, 반환
  - `ReservationLifecycle`: 전이 네 가지와 사건 기록, 트랜잭션 필수
  - `StayCompletionRule`
  - `LockFailures`
  - `ReservationStatusChangedPayload`
  - `IllegalReservationTransitionException`
- 열거: `room.enums.CancelType`, `room.enums.ReservationStatusCause`
- 스크립트: `scripts/migration/post-baseline-entity-revert.sql`
- 테스트: 아래 "요구사항별 테스트와 결과" 표에 있습니다.

### 바꿈

- `Reservation` 엔티티: `cancelType`, 스냅샷 참조 `accommodation`·`host`를 추가했습니다(수정 불가 매핑, 외래 키 이름 명시).
- `ErrorType.ACCOMMODATION_HOST_NOT_FOUND`(r0006, 409)를 추가했습니다(사람 결정 2026-11-29, 메시지 7b032e02).
- `ReservationService.reserveRoom`
  - READ COMMITTED 트랜잭션 하나로 바꿨습니다.
  - 잠금 대기 3초를 설정하고 끝나면 복원합니다.
  - 잠금 실패를 409로 바꿉니다.
  - 결과 로그를 한 줄 남깁니다(`reservation.create`).
  - 응답 DTO와 경로는 그대로입니다.
- `DistributedLockExecutor`를 지웠습니다(사용처가 예약 생성뿐). `RedissonConfig`는 그대로입니다.
- `MigrationTest`: V5 기대값(실행 6, 기준선 후 5, 표 25 그대로)과 구조 테스트 3건을 추가했습니다.
- `scripts/verify.sh`
  - Flyway 이력 기대값에 `5:SQL:1`을 추가했습니다.
  - 기준선 경로에서 되돌림 SQL을 Hibernate 기준 스키마에서만 실행합니다.
- `scripts/migration/README.md`: 기준선 경로 설명을 한 줄 추가했습니다.
- `yeogi-common/build.gradle`: `testKst`에 `StayCompletionRuleTest`를 추가했습니다.
- `verification/baseline-existing-features.md`: RS2·RS3 판정(FAIL→PASS)과 예약 생성 처리 상태를 고쳤습니다.

### 바꾸지 않음

- 고객 보안 파일(`JwtAuthenticationFilter`, `SecurityConfig`)
- 결제·취소(`PaymentService`), 만료 배치
- 사람의 파일(`.env.sample`, `.gitignore`, 루트 `README.md`)

`git diff origin/feature-try-ai-dlc`로 확인했습니다.

## 주요 구현 결정

- **잠금 순서와 범위**
  - 재고 행을 숙박일마다 기본 키 한 건씩 `PESSIMISTIC_WRITE`로, 날짜 오름차순으로 잠급니다. 목록 질의 하나로 잠그면 옵티마이저가 고른 인덱스에 따라 순서가 달라질 수 있어서입니다.
  - 객실 행은 잠그지 않고, 기본 키 조건부 UPDATE로 배정합니다. `room`에는 (유형, 날짜) 인덱스가 없어 잠금 조회가 같은 유형의 모든 날짜 행을 잠그기 때문입니다.
- **격리 수준**: READ COMMITTED입니다. 앞 예약이 커밋한 배정을 최신 값으로 봐서 거짓 거부가 없고, 틈 잠금도 없습니다.
- **잠금 대기 한도**
  - `Session.doWork`로 `SET SESSION innodb_lock_wait_timeout = 3`을 실행하고, `finally`에서 `DEFAULT`로 되돌립니다. 이 방법은 flush가 없어 원래 예외를 가리지 않습니다.
  - 복원이 실패하면 원래 예외에 붙이고, Hikari `evictConnection`으로 연결을 풀에서 뺍니다.
- **잠금 실패 판정**: 원인 사슬에서 MySQL 1205·1213, SQLState 40001, JPA·Spring 잠금 예외를 찾습니다. `EntityManager`를 직접 쓰면 Spring Data 예외 변환이 적용되지 않기 때문입니다.
- **사건**: 네 필드 record 본문입니다(`previousStatus`는 생성 때 null). U2 기록 기능으로 같은 트랜잭션에 남깁니다.
- **Hibernate 기준 스키마와의 일치**: 외래 키 이름은 `@ForeignKey`로 명시합니다. 열 위치는 V5의 `AFTER`로 맞췄고, `verify.sh` 첫 비교에서 확인했습니다.

## 계획과 다른 점

- `StayCompletionRule`에 생성자가 둘(공개용, 테스트용) 있어, 공개 생성자에 `@Autowired`를 붙였습니다.
- 대역 설정 방식: 기록 기능은 트랜잭션 필수 프록시 뒤에 있습니다. 그래서 실패 주입 테스트의 `@MockitoSpyBean` 대역 설정을 트랜잭션 안에서 합니다.
- `ReservationInventoryIntegrationTest`(yeogi-common, DB)를 추가했습니다. 계획에는 customer 쪽 통합 테스트만 있었는데, 그것만으로는 JaCoCo 변경 줄 커버리지가 모듈별로 계산되어 69.6%에 그쳤기 때문입니다. 추가 뒤 92.9%입니다.
- 기존 결제 취소와 겹치는 테스트: 기존 취소 API는 DB에 아무것도 저장하지 않습니다(기준선 PY2, U5 범위). 그래서 이 테스트는 "500 없음, 이중 배정 없음, 재고 ≥ 0"만 확인합니다. 기존 만료 배치는 다른 앱이라 겹침 실행을 하지 않았습니다. 교착 경로는 `ReservationLockTimeoutTest`의 반대 순서 잠금으로 확인합니다.

## 변경 전 실행 기록 (NFR8.5, NFR8.6, cicd-pipeline 4절)

- 커밋 A `9f83179`: 테스트만 넣고 제품 코드는 바꾸지 않았습니다.
- 실행: 2026-11-28T17:56:51Z(UTC), 격리 스키마 `yeogi_verify_u4_pre`, MySQL 8.4
- 명령: `./gradlew :yeogi-customer:test --rerun --tests '*ReservationCharacterizationTest' --tests '*ReservationConcurrencyTest'`

| 테스트 | 변경 전 | 변경 후 |
|---|---|---|
| `ReservationCharacterizationTest`(RS1, r0001, r0002) | 3/3 통과 | 3/3 통과 |
| RS2 재현(래치 동시 출발, 10회) | **10회 중 10회 실패**. 매번 3건 모두 200, 예약 3건, 객실 연결 1개, 재고 1(1회는 0) | 10회 모두 통과(예약 2건, 객실 2개, 재고 0) |
| RS3(매진 뒤 예약) | **실패**. 200, 예약 3→4, 재고 0→-1, 객실 없는 예약 2건 | 통과(404, 변화 없음) |

변경 전 결과는 기준선 키트의 RS2·RS3 FAIL 기록과 같습니다.

## 요구사항별 테스트와 결과

공통 명령(격리 값): `VERIFY_DB_NAME=yeogi_verify_u4 BASELINE_PORT_OFFSET=10 BASELINE_REDIS_DB=1 ./scripts/verify.sh`. MySQL 8.4에서 실행했고, 마이그레이션 계정은 이번 검증 실행에만 root를 썼습니다.

| 요구사항 | 테스트 | 결과 |
|---|---|---|
| FR5.1, BR1.1, NFR7.10 | `ReservationCreateFlowTest.snapshotIsStoredAndSurvivesHostChange`(숙소 호스트를 바꾼 뒤에도 accommodation_id·host_id 그대로) | 통과 |
| BR1.2 | `ReservationCreateFlowTest.accommodationWithoutHostIs409R0006WithoutChanges`(409, r0006, 메시지, 예약·재고·객실 변화 없음) | 통과 |
| BR1.3, BR2.2 | `MigrationTest.existingReservationsKeepEmptySnapshotAndCancelType` | 통과 |
| FR3.1, BR2.1 | `ReservationLifecycleIntegrationTest`(CUSTOMER_CANCEL, UNPAID_EXPIRED), `ReservationStatusChangeTest.allowedTransitions…` | 통과 |
| FR3.2, BR3.1 | `StayCompletionRuleTest` 6건(KST 자정 직전 거짓·직후 참, 체크아웃 당일 거짓, 월말, PENDING·CANCELED 거짓, 시계 시간대 무관). `testKst`(JVM Asia/Seoul)에서도 6/6 | 통과 |
| FR4.1, BR4.1, BR4.2, NFR7.20 | `ReservationCreateFlowTest.createdEventIsRecordedOnceWithContractPayload`, `ReservationLifecycleIntegrationTest`(사건 순서 CREATED→PAID→CUSTOMER_CANCEL), `ReservationStatusChangeTest` 4건(허용·거부 전이, 본문 4필드) | 통과 |
| BR4.3, NFR7.22 | `ReservationLifecycleIntegrationTest.paidThenCustomerCancel…`(재고 반환 1회, 재취소 거부), `releasedRoomsCanBeReservedAgain`, `ReservationInventoryIntegrationTest.release…` | 통과 |
| NFR7.21 | `ReservationLifecycleIntegrationTest.transitionWithoutTransactionIsRejected` | 통과 |
| NFR7.19 | `ReservationCreateFlowTest.eventFailureLeavesNoReservationStockOrRoomChange`, `ReservationLifecycleIntegrationTest.eventFailureRollsBackTheTransition` | 통과 |
| FR8.1, FR8.2, BR5.1~BR5.3, NFR7.11, NFR8.6 | `ReservationConcurrencyTest` RS2 10회·RS3, `ReservationInventoryIntegrationTest`(조건부 배정·차감, 재고 0 미만 거부) | 통과 |
| NFR7.18 | `ReservationConcurrencyTest.tenConcurrentRequests…`(10건 중 200 2건, 나머지 404, 500 없음, 47ms) | 통과 |
| NFR7.16 | `ReservationConcurrencyTest.otherDateIsNotBlockedByAHeldStockRow`(다른 날짜 행이 잠긴 동안 200, 14ms) | 통과 |
| BR5.4, NFR8.4 | `ReservationLockTimeoutTest.lockWaitTimeoutIs409…`(3,048ms 뒤 409 l0001, 변화 없음, 풀 연결 모두 기본 대기값) | 통과 |
| NFR8.8 | `ReservationLockTimeoutTest.deadlockLoserIs409WithoutChanges`(교착에서 예약 요청이 희생자, 409, 변화 없음) | 통과 |
| NFR7.11(기존 쓰기와 겹침) | `ReservationConcurrencyTest.overlapWithLegacyCancel…`(200·404만, 500 없음, 이중 배정 없음) | 통과 |
| NFR7.12 | `ReservationStatusChangeTest.payloadSerializesToExactlyFourContractFields`, 생성 사건 본문 4필드 | 통과 |
| NFR7.13, NFR7.23 | `ReservationCreateFlowTest.resultLogLinesHaveIdOrReasonOnly` | 통과 |
| NFR7.14 | r0001·r0002(특성 테스트), b0001(`unknownUserIs404WithoutChanges`), r0006, l0001. 코드·메시지·DB 상태 확인 | 통과 |
| NFR7.15 | `git diff origin/feature-try-ai-dlc`에 보안 파일 없음 | 확인 |
| NFR7.17 | 코드: 예약 생성에 Redis 잠금 없음, `DistributedLockExecutor` 삭제 | 리뷰로 확인 |
| NFR8.3 | `ReservationCreateFlowTest` 출력: 2박 생성 24ms(목표 1초) | 통과 |
| NFR8.5, NFR8.7 | `ReservationCharacterizationTest` 변경 전·후 3/3(응답 필드 8개) | 통과 |
| 스키마 | `MigrationTest` 16건(V5 열 위치·타입, 외래 키·인덱스 이름, 잘못된 참조 거부) | 통과 |

## 전체 실행 결과

| 명령 | 결과 |
|---|---|
| `./scripts/verify.sh`(위 격리 값) | **종료 코드 0**. 신규 설치와 기존 DB 기준선 스키마 동등(V5 되돌림 포함), Flyway 이력 1·1.1·2·3·4·5. Java 테스트 129건 실패 0, `testKst` 14건 실패 0. 변경 Java 줄 커버리지 92.9%(171/184). Python 189건 통과, 커버리지 97.18% |
| 기준선 키트(`BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`: reset → start-apps → run-scenarios → run-batch → stop-apps) | 32 PASS · 3 FAIL(PY2·PY3·PY4, U5 범위). `compare.sh`(현재 `baseline-existing-features.md` 판정 대비): **RS2·RS3 FAIL→PASS, 회귀 0건** |

PR 전에 최신 `origin/feature-try-ai-dlc`(`9cc83c2`, bugfix #47~#50 포함)를 병합했습니다(`501fe2d`, 충돌 없음). 병합한 상태에서 다시 실행한 결과는 다음과 같습니다.
- `verify.sh` 종료 코드 0(Java 테스트 180건 실패 0, 변경 줄 커버리지 92.9%, Python 189건 통과)
- 기준선 키트 32 PASS · 3 FAIL. 통합 브랜치 문서 판정 대비 RS2·RS3 FAIL→PASS, 회귀 0건

단위 확인 검증(`bolt checkpoint --action verify`) 첫 실행은 `yeogi-admin` `TermServiceTest.updateTermContent_OptimisticLocking`이 `UnnecessaryStubbingException`으로 실패해 종료 코드 1이었습니다.
- 이 테스트는 두 스레드가 같은 Mockito 대역을 동시에 설정하는 기존 테스트(#20)이고, 실행 순서에 따라 결과가 바뀝니다.
- U4는 이 파일과 admin 코드를 바꾸지 않았습니다.
- 다시 실행하니 통과했습니다(종료 코드 0). 흔들리는 기존 테스트로 Main에 보고합니다.

커버리지에서 빠진 13줄은 `ReservationService`의 대기 설정 복원 실패 경로(연결 제거)입니다. 실제 DB에서 SET 실패를 만들 방법이 없어 테스트하지 않았습니다.

## 알려진 한계(범위 밖)

- 기존 결제 취소와 만료 배치는 U5·U6이 전이 기능으로 바꾸기 전까지 그대로입니다.
  - 잠금 없이 읽은 재고에 1을 더해 저장하므로, 예약 생성과 겹치면 재고 값이 어긋날 수 있습니다(음수·이중 배정은 아님).
  - 그 경로로 취소된 예약에는 취소 유형과 상태 변경 사건이 없습니다.
- 예약 API는 요청 본문의 userId를 그대로 씁니다(인증 없음).
- checkIn ≥ checkOut 요청은 지금처럼 0박·0원 예약이 됩니다. 별도 bugfix 후보입니다.
- U4 이전 예약과, 앱만 이전 버전으로 되돌린 동안 만든 예약은 스냅샷이 비어 있습니다. 귀속은 초기 반영(U7)이 판단합니다.
- 코드 리뷰 1차 READY(Minor 5건, `reviews/review-01.md`)의 내용은 다음과 같습니다.
  - 교착 테스트는 고정 대기(700ms)와 InnoDB의 희생자 선택에 기대므로 드물게 흔들릴 수 있습니다. 또 409만으로는 교착과 대기 초과를 구분하지 못합니다.
  - 기존 취소와 겹치는 테스트는 "500 없음, 이중 배정 없음"만 증명합니다(위 "계획과 다른 점").
  - **U5·U6이 지킬 조건**: 전이 기능에는 같은 트랜잭션에서 읽은(관리 상태) 예약 엔티티를 넘겨야 합니다. 분리된 엔티티를 넘기면 `@Version` 보호가 빠집니다. 취소 전이 뒤 `reservation.getRooms()`는 벌크 UPDATE 전 값이라 다시 쓰지 않습니다.
  - 대기 설정 복원은 서버 전역값(`DEFAULT`)으로 합니다. 지금 연결 풀은 세션 초기 설정을 두지 않으므로 이것이 원래 값입니다.
  - 재고 행 잠금 조회(`find`)는 이미 영속성 문맥에 있는 엔티티를 새로 읽지 않습니다. 지금 흐름에서는 먼저 읽는 일이 없고, 조건부 UPDATE가 마지막 방어선입니다.
- 루트 `README.md`의 "기존 서비스 기능 검증 현황"은 사람의 파일이라 고치지 않았습니다. 바꿀 줄은 PR 본문에 적고 Main에 반영을 요청합니다.
