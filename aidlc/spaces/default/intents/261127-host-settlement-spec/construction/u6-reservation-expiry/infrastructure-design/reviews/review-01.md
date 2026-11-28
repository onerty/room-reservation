## Review

**Verdict:** NOT-READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Critical | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/infrastructure-design/cicd-pipeline.md > 1절 표 `yeogi-batch src/test/resources/application.yaml` (같은 내용: infrastructure-specification.md > 2절 표 첫 행) | 지금 `yeogi-batch/src/test/resources/`는 없고, 데이터 소스 설정(`url: ${P6SPY_DB_URL}`, `username`, `password`, `driver-class-name`, 시간대 설정, `spring.batch.job.enabled: false`)은 모두 `src/main/resources/application.yaml`에만 있습니다. 시험 클래스패스에서는 시험 자원이 main 자원보다 앞서므로 같은 이름의 `application.yaml`을 만들면 main 설정을 합치지 않고 가려 버립니다(Spring Boot는 `classpath:/application.yaml`을 한 파일만 읽음). 그러면 `RoomGenerationJobTest`와 새 `@SpringBootTest` 시험 전부가 `${P6SPY_DB_URL}` 없이 데이터 소스를 못 만들어 컨텍스트 기동에 실패하거나, 기본 `ddl-auto`·배치 Job 자동 실행이 달라집니다. 이 명세대로 구현하면 verify.sh의 `./gradlew test`가 깨집니다. | 시험 자원 파일 이름을 `application.yaml`로 두지 않습니다. 안전한 방법 중 하나를 고릅니다. (a) `yeogi-batch/build.gradle`의 `tasks.named('test')`에 `systemProperty 'yeogi.batch.reservation-expiry.enabled', 'false'`를 더합니다(시험 자원 파일 없음, main 설정 그대로). (b) `@ConditionalOnProperty(..., matchIfMissing = true)`로 두고 시험 클래스에 `@SpringBootTest(properties = "yeogi.batch.reservation-expiry.enabled=false")` 또는 공통 시험 어노테이션을 씁니다. (c) 꼭 파일이 필요하면 `src/test/resources/application-test.yaml` 같은 프로파일 파일과 `@ActiveProfiles("test")`를 씁니다(이 경우도 main `application.yaml`은 그대로 로드됨). 스케줄러 시험(`ReservationExpireSchedulerTest`)은 `properties`로 `enabled=true`를 줍니다. 두 문서의 해당 행과 `traceability.json`의 대상 표기를 같이 고칩니다. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/infrastructure-design/cicd-pipeline.md > 2절 변경 전 실행 3단계 | 변경 전 실행에서 "`DB_URL`과 `P6SPY_DB_URL`은 같은 스키마입니다"라고만 적었습니다. 배치 앱은 `P6SPY_DB_URL`(`jdbc:p6spy:mysql://...` 형태)만 읽고, `DB_USERNAME`·`DB_PASSWORD`와 격리된 `SPRING_DATA_REDIS_DATABASE`(1)도 필요합니다. `verify.sh`는 이 값들을 `stage_spring` 안에서만 만들고 export하므로, 수동 실행에서 빠뜨리면 개발 스키마나 Redis DB 0을 쓸 위험이 있습니다. 또 특성 시험은 변경 전 코드에서 `@MockitoBean ReservationExpireJobRunner`가 필요한데(없으면 기동 시 러너가 실제 만료 작업을 돌림), 구현에서 러너를 지우면 그 참조가 컴파일 오류가 됩니다. 이 전환(러너 참조 제거)이 3단계 "의도한 변경만 반영"에 적혀 있지 않습니다. | 2절에 변경 전 실행의 환경 값을 명시합니다. `DB_URL=<endpoint>yeogi_verify_u6_pre<query>`, `P6SPY_DB_URL=jdbc:p6spy:mysql:...` 같은 스키마, `DB_USERNAME`·`DB_PASSWORD`(.env), `SPRING_DATA_REDIS_DATABASE=1`, `SPRING_DOCKER_COMPOSE_ENABLED=false`. 개발 스키마가 아님을 확인하는 점도 적습니다. 특성 시험이 지울 러너를 `@MockitoBean`으로 막는다는 점과, 구현 커밋에서 그 선언을 지우는 것이 "의도한 변경"에 포함된다는 점(`RoomGenerationJobTest`와 함께)을 3단계에 한 줄로 더합니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/infrastructure-design/cicd-pipeline.md > 2절 순서 5 | 기준선 키트의 BA1(`run-batch.sh`)은 `bootJar`로 띄운 앱의 기동 로그에서 `ReservationExpireJob]] completed`를 기다립니다. 이 문장은 스케줄러가 `initial-delay PT0S`로 첫 실행을 같은 방식의 로그로 남길 때만 성립하고, 시험 자원(`enabled=false`)은 jar에 들어가지 않으므로 키트에서는 기본값 `true`가 적용됩니다. 이 가정이 문서에 없습니다. 기준선 대상 예약은 `created_at`을 20분 앞당기므로 15분 유예와는 맞습니다. | 순서 5에 "키트는 bootJar라 기본값(enabled=true, initial-delay PT0S)으로 돌고, 작업 이름·`completed` 로그 형식은 유지된다"는 점을 한 줄로 적고, 로그 형식이 바뀌면 `run-batch.sh`의 대기 조건을 U6에서 같이 고치도록 명시합니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 직접 확인: `scripts/verify.sh` | `./gradlew test --rerun`이 `DB_URL`, `P6SPY_DB_URL`(`jdbc:p6spy:mysql:` 변환), `SPRING_DATA_REDIS_DATABASE`를 export한 환경에서 실행 | 배치 시험은 격리 스키마를 받습니다. 시험 환경값 전달은 문제 없음 |
| 직접 확인: 스키마 변경 없음 | `verify.sh`의 두 스키마 비교와 Flyway 이력 기대값(1, 1.1, 2~7)은 V8을 가정하지 않음. 쓰는 표(`reservation`, `room`, `room_type_stock`, `payment`, `settlement_event`, `BATCH_*`)는 기존 것 | 문서의 "스키마 변경 없음"은 맞음. verify 기대값·Hibernate 비교·표 목록 파일 변경 불필요 |
| 직접 확인: `scripts/e2e/run-e2e.sh` | 180행 `check_junit ... "Python 끝단 간" 8`(U9 6 + U5 2). Spring 생산자는 `SettlementE2eProducerTest`를 `DB_URL`/`P6SPY_DB_URL`로 실행 | 8 → 9 변경 대상이 정확함. 주석 "U9 6건 + U5 2건"도 U6 1건으로 갱신해야 함(Minor, 이름만) |
| 직접 확인: `yeogi-batch` 시험 | `RoomGenerationJobTest`가 `ReservationExpireJobRunner`를 `@MockitoBean`으로 참조(삭제 시 컴파일 오류, 문서가 수정 대상으로 이미 적음). `BatchTimeZoneTest`는 `@JdbcTest`라 스케줄러·`application.yaml` 교체의 영향이 컨텍스트 전체 기동만큼 크다는 점은 같음(데이터 소스 필요). `ClockConfigTest`는 순수 단위 시험 | 위 Critical의 영향 범위는 `RoomGenerationJobTest`·`BatchTimeZoneTest`·신규 시험 전부 |
| 직접 확인: 루트 `build.gradle` | `tasks.named('test')`에 `systemProperty`를 더하는 구조가 이미 있음(identity 키). `yeogi-batch/build.gradle`에는 시험 설정 없음 | 시스템 속성 방식(a)이 가장 단순하고 기존 관례와 맞음 |

### Summary

스키마 변경 없음, 격리 값 전달, 끝단 간 최소 건수 변경은 실제 저장소와 맞습니다. 그러나 `yeogi-batch/src/test/resources/application.yaml`을 새로 만들면 main의 데이터 소스 설정이 가려져 배치 시험 전체가 깨지므로, 시스템 속성이나 프로파일 방식으로 바꿔야 구현할 수 있습니다. 변경 전 실행 절차의 환경 값과 러너 참조 전환도 함께 보강하세요.
