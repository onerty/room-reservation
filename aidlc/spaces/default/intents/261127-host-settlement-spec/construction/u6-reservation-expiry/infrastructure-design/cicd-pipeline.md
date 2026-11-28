# U6 CI/CD 설계: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서: `construction/u6-reservation-expiry/nfr-design/`(전체), `construction/u6-reservation-expiry/functional-design/functional-spec.md`(7절 구현 순서), `inception/domain-design/components.md`(ReservationExpiry), `construction/github-tracking.md`(구현 단계 실행 기준), `scripts/verify.sh`, `scripts/baseline/run-batch.sh`, `scripts/e2e/run-e2e.sh`

`.github/workflows/main.yml`은 바꾸지 않습니다. CI는 `./scripts/verify.sh`를 실행하므로 아래 변경이 CI에도 그대로 적용됩니다.

## 1. 바뀌는 것

| 파일 | 변경 |
|---|---|
| yeogi-common `reservation/` | `ReservationExpiry`, `ExpiryOutcome`, `ReservationExpiredPayload`, `LockWaitScope` 신규 |
| yeogi-batch `reservation/` | `ReservationExpireJobConfig` 다시 씀(Tasklet), `ReservationExpireTasklet`·`ExpiryTargetQuery`·`ReservationExpireScheduler`·`ReservationExpiryProperties` 신규, `ReservationExpireJobRunner` 지움, `ReservationRepository`의 쓰지 않는 조회 지움 |
| `yeogi-batch/build.gradle` | `test` 작업에 `systemProperty 'yeogi.batch.reservation-expiry.enabled', 'false'`(시험 자원 `application.yaml`은 만들지 않음: infrastructure-specification 2절) |
| yeogi-batch 시험 | `room/RoomGenerationJobTest`(지운 러너의 `@MockitoBean` 제거), 새 `reservation/` 시험: `ReservationExpireCharacterizationTest`(NFR8.19, 커밋 A), `ReservationExpiryFlowTest`(만료·건너뜀·이전 데이터·경계·시간대·로그·실행 기록: NFR7.61·7.65·7.67~7.71), `ReservationExpiryConcurrencyTest`(두 실행, 결제 두 방향, 결제 진행 중, 잠금 범위: NFR3.19·3.20·8.18), `ReservationExpiryKeysetTest`(NFR3.21), `ReservationExpiryFailureInjectionTest`(NFR7.63·7.64), `ReservationExpireSchedulerTest`(NFR8.21), `ReservationExpiryPerformanceTest`(NFR8.17) |
| yeogi-common 시험 | `ReservationExpiredPayloadTest`(NFR7.62) |
| yeogi-customer 시험 | `PaymentFlowTest`에 1건: 만료 뒤 결제 409 r0002(NFR7.67). `SettlementE2eProducerTest`에 R6 만료(reliability-design 4절) |
| `settlement-service/tests/e2e/test_skeleton.py`, `scripts/e2e/run-e2e.sh` | 만료 시험 1건, Python 최소 건수 8 → 9 |

- 배치 시험은 실제 MySQL 격리 스키마(`DB_URL`/`P6SPY_DB_URL`, verify.sh가 만듦)에서 돕니다. 지금의 `RoomGenerationJobTest`와 같습니다.

## 2. 검증 순서와 격리 값

- 격리 값(Main 배정): `VERIFY_DB_NAME=yeogi_verify_u6`, `BASELINE_PORT_OFFSET=10`, `VERIFY_REDIS_DB=1`. 기준선 키트에는 `BASELINE_REDIS_DB=1`을 함께 줍니다.

| 순서 | 커밋·명령 | 기록 |
|---|---|---|
| 1 | 커밋 A(시험만, 제품 코드 변경 없음): 만료 배치 특성 시험 | 커밋 해시 |
| 2 | 커밋 A 상태에서 변경 전 실행(아래) | 통과 수, 명령, 날짜, 커밋 해시 |
| 3 | 구현 커밋 뒤 같은 시험. 의도한 변경(생성 시각 기준, 사건, 건별 트랜잭션, 주기)만 시험에 반영 | 모두 통과 |
| 4 | `./scripts/verify.sh`(격리 값) | 종료 코드 0(끝단 간 포함) |
| 5 | 기준선 키트 세 번 연속 + `compare.sh` | BA1·BA2 매번 PASS, 회귀 0건(reliability-design 5절) |

- 변경 전 실행은 U4·U5와 같은 방식입니다.
  1. `yeogi_verify_u6_pre`를 만듭니다.
  2. `./gradlew :yeogi-migration:bootRun`을 실행합니다.
  3. 다음 환경 변수를 주고 `./gradlew :yeogi-batch:test --tests '*ReservationExpireCharacterizationTest'`를 실행합니다. `verify.sh`는 이 값들을 `stage_spring` 안에서만 만들므로 직접 줍니다.
     - `DB_URL=jdbc:mysql://<호스트>/yeogi_verify_u6_pre<원래 질의 문자열>`
     - `P6SPY_DB_URL=jdbc:p6spy:mysql://<같은 값>`
     - `DB_USERNAME`·`DB_PASSWORD`(.env의 앱 계정)
     - `SPRING_DATA_REDIS_DATABASE=1`, `SPRING_DOCKER_COMPOSE_ENABLED=false`
     - 마이그레이션 단계에만 `MIGRATION_DB_USERNAME`·`MIGRATION_DB_PASSWORD`
     - U4·U5의 실행 스크립트와 같고, 값은 출력하지 않습니다.
  4. 스키마를 지웁니다.
- 특성 시험은 기존 작업을 `JobLauncherTestUtils`로 직접 실행합니다.
  - 커밋 A(변경 전)의 특성 시험과 `RoomGenerationJobTest`는 기동 러너 두 개(`ReservationExpireJobRunner`, `RoomGenerationJobRunner`)를 `@MockitoBean`으로 막습니다. 지금 `RoomGenerationJobTest`와 같은 방식입니다.
  - 러너를 지우는 구현 커밋에서 두 시험의 `ReservationExpireJobRunner` `@MockitoBean` 줄을 함께 지웁니다. 그래서 컴파일이 깨지는 중간 커밋이 없습니다. 그 뒤에는 `build.gradle`의 시험 속성으로 스케줄러가 꺼져 있습니다. `yeogi-batch/build.gradle`의 시험 속성 추가도 스케줄러를 만드는 같은 구현 커밋에 넣습니다(인프라 리뷰 2차 Minor).
- 기준선 판정이 바뀌면 PR 본문에 적고 Main에 반영을 요청합니다. 예상은 변화 없음입니다(BA1 PASS 유지).

## 3. 병합

- 구현 시작 전과 PR 전에 최신 `origin/feature-try-ai-dlc`를 병합합니다(Main의 docs PR 포함).
- yeogi-batch는 bugfix 단위(#21 등)가 이미 바꾼 파일입니다. 그래서 병합할 때 `RoomGenerationJobTest`와 배치 설정 충돌을 확인합니다.
