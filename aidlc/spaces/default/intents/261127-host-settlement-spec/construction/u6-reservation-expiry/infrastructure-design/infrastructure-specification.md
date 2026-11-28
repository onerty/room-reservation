# U6 인프라 명세: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서: `construction/u6-reservation-expiry/nfr-design/`(전체), `construction/u6-reservation-expiry/functional-design/functional-spec.md`(7절 구현 순서), `inception/domain-design/components.md`(ReservationExpiry), `construction/github-tracking.md`(구현 단계 실행 기준), `scripts/verify.sh`, `scripts/baseline/run-batch.sh`, `scripts/e2e/run-e2e.sh`

## 1. 저장소

- 스키마 변경이 없습니다. Flyway V8, Hibernate 기준 스키마 되돌림 문장, 표 목록 파일은 바꾸지 않습니다. 그래서 `verify.sh`의 두 스키마 비교와 Flyway 이력 기대값(1~7)은 그대로입니다.
- 쓰는 표는 기존 공유 스키마의 `reservation`, `room`, `room_type_stock`, `payment`(읽기), `settlement_event`, `BATCH_*`(V2)입니다.

## 2. 앱 설정 (yeogi-batch)

| 설정 키 | 기본값 | 뜻 |
|---|---|---|
| `yeogi.batch.reservation-expiry.enabled` | `true` | 주기 실행을 켬. 배치 시험은 `yeogi-batch/build.gradle`의 `test` 작업 `systemProperty`로 `false`를 줍니다(아래) |
| `yeogi.batch.reservation-expiry.initial-delay` | `PT0S` | 기동 러너가 끝난 뒤 첫 실행까지 |
| `yeogi.batch.reservation-expiry.fixed-delay` | `PT5M` | 직전 실행이 끝난 뒤 다음 실행까지(FR9.1) |
| `yeogi.batch.reservation-expiry.grace` | `PT15M` | 생성 후 만료까지(FR9.2) |
| `yeogi.batch.reservation-expiry.page-size` | `200` | 키셋 한 페이지 |
| `yeogi.batch.reservation-expiry.max-per-run` | `10000` | 한 실행의 전체 상한(NFR8.17의 1,000 이상) |

- **시험에서 끄는 방법**(인프라 리뷰 1차 Critical): `yeogi-batch/src/test/resources/application.yaml`은 만들지 않습니다. 같은 이름의 시험 자원은 main의 `application.yaml`을 합치지 않고 가려, 데이터 소스와 `spring.batch.job.enabled: false`가 사라지기 때문입니다.
  - 대신 `yeogi-batch/build.gradle`에 `tasks.named('test') { systemProperty 'yeogi.batch.reservation-expiry.enabled', 'false' }`를 더합니다. 루트 `build.gradle`이 고객 모듈에 쓰는 것과 같은 방식입니다.
  - 주기 시험(`ReservationExpireSchedulerTest`)만 `@SpringBootTest(properties = {"yeogi.batch.reservation-expiry.enabled=true", "…fixed-delay=PT1S"})`로 켭니다. `@SpringBootTest` 속성이 시스템 속성보다 우선합니다.
- **기준선 키트 BA1**: `bootJar`로 실행하므로 시험 설정을 쓰지 않고 기본값으로 돕니다(enabled=true, initial-delay 0초).
  - BA1은 작업 이름 `ReservationExpireJob`과 Spring Batch의 `Job: [SimpleJob: [name=ReservationExpireJob]] completed` 로그에 기댑니다. 그래서 작업 이름과 `JobLauncher`(TaskExecutorJobLauncher) 실행 방식을 유지합니다.
  - 기준선 대상 예약은 `created_at`을 20분 당기므로 15분 기준에서도 만료됩니다.
- 비밀값은 없습니다. 기존 DB·Redis 환경 변수를 그대로 씁니다. 새 환경 변수가 없으므로 `.env.sample`(사람의 파일)을 바꾸지 않습니다.
- 운영에서 배치 앱은 지금처럼 하나만 띄웁니다. 둘을 띄워도 결과는 같습니다(scalability-design 1절).

## 3. 정산 서비스 쪽

- 정산 서비스 코드는 바꾸지 않습니다. U9의 `ReservationExpired` 처리(`_reservation_expired`)와 대사 질의를 그대로 씁니다.
- 끝단 간 시험에 Python 시험 1건을 더하고, `scripts/e2e/run-e2e.sh`의 Python 최소 건수를 8에서 9로 올립니다.
