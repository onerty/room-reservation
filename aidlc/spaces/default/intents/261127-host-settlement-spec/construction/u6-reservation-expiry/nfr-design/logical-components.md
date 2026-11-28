# U6 논리 구성: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서: `construction/u6-reservation-expiry/nfr-requirements/`(전체), `construction/u6-reservation-expiry/functional-design/`(BR1~BR4), `inception/contract-design/contract-summary.md`(C2, C3), `inception/domain-design/decisions.md`(ADR-010, ADR-015), 기존 코드(`yeogi-batch` reservation·config, `yeogi-common` reservation·settlement.outbox)

## 1. 구성 요소

| 구성 요소 | 위치 | 책임 | 근거 |
|---|---|---|---|
| `ReservationExpiry` | yeogi-common `reservation` | 예약 한 건 만료(`expireOne(reservationId, cutoff)`). 새 트랜잭션(REQUIRES_NEW, READ COMMITTED)을 직접 열고, 잠금 대기 3초 설정·복원, 예약 행 잠금 조회, 다시 확인, U4 `expireUnpaid`, `ReservationExpired` 기록을 합니다. 결과는 `ExpiryOutcome`(EXPIRED, NOT_PENDING, NOT_DUE, NEEDS_REVIEW)이고, 실패는 예외로 올립니다 | BR2, BR3, NFR7.63 |
| `ExpiryOutcome` | yeogi-common `reservation` | 위 결과와 이전 PENDING 결제 ID(있으면) | BR2.4, NFR7.70 |
| `ReservationExpiredPayload` | yeogi-common `reservation` | 계약 C2 본문(reservationId, cancelType) | NFR7.62 |
| `LockWaitScope` | yeogi-common `reservation` | 세션 `innodb_lock_wait_timeout` 설정·DEFAULT 복원, 복원 실패 시 연결을 풀에서 뺌(U4·U5와 같은 동작). U6만 씁니다. U4·U5 코드는 바꾸지 않습니다 | NFR8.18 |
| `ExpiryTargetQuery` | yeogi-batch `reservation` | 키셋 대상 조회(ID·정렬 키만, 잠금 없음)와 생성·수정 시각이 모두 없는 PENDING 수 | BR1.2, NFR3.21 |
| `ReservationExpireTasklet` | yeogi-batch `reservation` | 시작 시각 s와 기준 시각 s − 15분을 Clock으로 정하고, 페이지를 이어 읽으며 건마다 `expireOne`을 부릅니다. 예외는 그 건만 잡아 실패로 셉니다. 단계 기록에 수를 남기고 요약 로그를 씁니다 | BR1, BR2.5, NFR7.69, NFR7.71 |
| `ReservationExpireJobConfig` 다시 씀 | yeogi-batch `reservation` | 작업 `ReservationExpireJob`, 단계 하나(Tasklet). 단계에는 `new ResourcelessTransactionManager()`를 직접 넘기고 빈으로 등록하지 않습니다. 빈으로 두면 Boot의 `JpaTransactionManager` 자동 구성이 물러나기 때문입니다(F-3). 건별 트랜잭션은 `ReservationExpiry`가 엽니다 | ADR-010, tech-stack |
| `ReservationExpireScheduler` | yeogi-batch `reservation` | `ApplicationReadyEvent`를 받은 뒤 `TaskScheduler.scheduleWithFixedDelay`로 등록합니다(첫 실행은 `initial-delay`, 기본 0초 뒤, 그다음 `fixed-delay`, 기본 PT5M). 기동 러너(`RoomGenerationJobRunner`)가 모두 끝난 뒤에 첫 실행이 시작되므로, 두 Job의 실행 생성이 겹치지 않습니다(NFR 설계 리뷰 1차 F-1). `@Scheduled`는 컨텍스트 갱신 직후 러너와 동시에 돌 수 있어 쓰지 않습니다. 실행마다 `runAt` 작업 파라미터를 줍니다. 작업 시작이 실패하면 ERROR를 남기고, 10초 뒤 한 번 다시 시도한 다음, 다음 주기로 넘깁니다. 설정으로 끕니다 | BR1.1, NFR8.21 |
| `ReservationExpiryProperties` | yeogi-batch `reservation` | `yeogi.batch.reservation-expiry.enabled`(true), `fixed-delay`(PT5M), `initial-delay`(PT0S), `grace`(PT15M), `page-size`(200), `max-per-run`(10000) | NFR8.17, NFR3.21 |
| `ReservationExpireJobRunner` | yeogi-batch | 지움(기동 시 실행은 스케줄러의 첫 실행이 맡음) | NFR8.21 |
| 작업 스케줄러 | yeogi-batch 스케줄러 설정 | `ThreadPoolTaskScheduler` 스레드 1개(이름 `reservation-expire-`). `@EnableScheduling`은 쓰지 않습니다 | NFR8.21, NFR3.22 |
| 기존 시험 수정 | yeogi-batch `room/RoomGenerationJobTest` | 지운 `ReservationExpireJobRunner`의 `@MockitoBean`을 빼고 `yeogi.batch.reservation-expiry.enabled=false`를 줍니다 | F-2 |
| 시험 설정 | `yeogi-batch/build.gradle` `test` 작업 `systemProperty` | 배치 시험은 기본으로 `yeogi.batch.reservation-expiry.enabled=false`입니다(같은 이름의 시험 자원 `application.yaml`은 main 설정을 가리므로 쓰지 않음, 인프라 리뷰 1차). 주기 시험(NFR8.21)만 `@SpringBootTest(properties = …enabled=true, fixed-delay 짧게)`로 켭니다 | F-2 |
| 끝단 간 확장 | `yeogi-customer` 시험 `SettlementE2eProducerTest` + `settlement-service/tests/e2e` | R6 예약을 만들고 생성 시각을 당긴 뒤 `ReservationExpiry.expireOne`으로 만료. Python이 만료 기록·원천 거래 0건 확인 | NFR7.66 |

## 2. 의존 방향

- `ReservationExpireScheduler` → `JobLauncher` → `ReservationExpireTasklet` → `ExpiryTargetQuery`, `ReservationExpiry`
- `ReservationExpiry` → `EntityManager`(잠금 조회), `LockWaitScope`, U4 `ReservationLifecycle`(→ `ReservationInventory`), U2 `SettlementEventRecorder`, `Clock`
- 기존 배치의 재고 직접 갱신(`RoomTypeStockRepository`)과 객실 직접 해제 코드는 지웁니다. 배치 `ReservationRepository`의 `findExpiredWithRooms`도 쓰지 않으므로 지웁니다.
- yeogi-common은 yeogi-batch를 모릅니다. 배치 설정 속성은 배치에만 있습니다.
