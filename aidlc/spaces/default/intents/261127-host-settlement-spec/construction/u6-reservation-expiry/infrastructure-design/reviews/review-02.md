## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 2
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Critical | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/infrastructure-design/cicd-pipeline.md > 1절 표 `yeogi-batch src/test/resources/application.yaml` (같은 내용: infrastructure-specification.md > 2절 표 첫 행) | 지금 `yeogi-batch/src/test/resources/`는 없고, 데이터 소스 설정(`url: ${P6SPY_DB_URL}`, `username`, `password`, `driver-class-name`, 시간대 설정, `spring.batch.job.enabled: false`)은 모두 `src/main/resources/application.yaml`에만 있습니다. 시험 클래스패스에서는 시험 자원이 main 자원보다 앞서므로 같은 이름의 `application.yaml`을 만들면 main 설정을 합치지 않고 가려 버립니다(Spring Boot는 `classpath:/application.yaml`을 한 파일만 읽음). 그러면 `RoomGenerationJobTest`와 새 `@SpringBootTest` 시험 전부가 `${P6SPY_DB_URL}` 없이 데이터 소스를 못 만들어 컨텍스트 기동에 실패하거나, 기본 `ddl-auto`·배치 Job 자동 실행이 달라집니다. 이 명세대로 구현하면 verify.sh의 `./gradlew test`가 깨집니다. | 시험 자원 파일 이름을 `application.yaml`로 두지 않습니다. 안전한 방법 중 하나를 고릅니다. (a) `yeogi-batch/build.gradle`의 `tasks.named('test')`에 `systemProperty 'yeogi.batch.reservation-expiry.enabled', 'false'`를 더합니다(시험 자원 파일 없음, main 설정 그대로). (b) `@ConditionalOnProperty(..., matchIfMissing = true)`로 두고 시험 클래스에 `@SpringBootTest(properties = "yeogi.batch.reservation-expiry.enabled=false")` 또는 공통 시험 어노테이션을 씁니다. (c) 꼭 파일이 필요하면 `src/test/resources/application-test.yaml` 같은 프로파일 파일과 `@ActiveProfiles("test")`를 씁니다(이 경우도 main `application.yaml`은 그대로 로드됨). 스케줄러 시험(`ReservationExpireSchedulerTest`)은 `properties`로 `enabled=true`를 줍니다. 두 문서의 해당 행과 `traceability.json`의 대상 표기를 같이 고칩니다. | Resolved (reviewer) |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/infrastructure-design/cicd-pipeline.md > 2절 변경 전 실행 3단계 | 변경 전 실행에서 "`DB_URL`과 `P6SPY_DB_URL`은 같은 스키마입니다"라고만 적었습니다. 배치 앱은 `P6SPY_DB_URL`(`jdbc:p6spy:mysql://...` 형태)만 읽고, `DB_USERNAME`·`DB_PASSWORD`와 격리된 `SPRING_DATA_REDIS_DATABASE`(1)도 필요합니다. `verify.sh`는 이 값들을 `stage_spring` 안에서만 만들고 export하므로, 수동 실행에서 빠뜨리면 개발 스키마나 Redis DB 0을 쓸 위험이 있습니다. 또 특성 시험은 변경 전 코드에서 `@MockitoBean ReservationExpireJobRunner`가 필요한데(없으면 기동 시 러너가 실제 만료 작업을 돌림), 구현에서 러너를 지우면 그 참조가 컴파일 오류가 됩니다. 이 전환(러너 참조 제거)이 3단계 "의도한 변경만 반영"에 적혀 있지 않습니다. | 2절에 변경 전 실행의 환경 값을 명시합니다. `DB_URL=<endpoint>yeogi_verify_u6_pre<query>`, `P6SPY_DB_URL=jdbc:p6spy:mysql:...` 같은 스키마, `DB_USERNAME`·`DB_PASSWORD`(.env), `SPRING_DATA_REDIS_DATABASE=1`, `SPRING_DOCKER_COMPOSE_ENABLED=false`. 개발 스키마가 아님을 확인하는 점도 적습니다. 특성 시험이 지울 러너를 `@MockitoBean`으로 막는다는 점과, 구현 커밋에서 그 선언을 지우는 것이 "의도한 변경"에 포함된다는 점(`RoomGenerationJobTest`와 함께)을 3단계에 한 줄로 더합니다. | Resolved (reviewer) |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/infrastructure-design/cicd-pipeline.md > 2절 순서 5 | 기준선 키트의 BA1(`run-batch.sh`)은 `bootJar`로 띄운 앱의 기동 로그에서 `ReservationExpireJob]] completed`를 기다립니다. 이 문장은 스케줄러가 `initial-delay PT0S`로 첫 실행을 같은 방식의 로그로 남길 때만 성립하고, 시험 자원(`enabled=false`)은 jar에 들어가지 않으므로 키트에서는 기본값 `true`가 적용됩니다. 이 가정이 문서에 없습니다. 기준선 대상 예약은 `created_at`을 20분 앞당기므로 15분 유예와는 맞습니다. | 순서 5에 "키트는 bootJar라 기본값(enabled=true, initial-delay PT0S)으로 돌고, 작업 이름·`completed` 로그 형식은 유지된다"는 점을 한 줄로 적고, 로그 형식이 바뀌면 `run-batch.sh`의 대기 조건을 U6에서 같이 고치도록 명시합니다. | Resolved (reviewer) |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/infrastructure-design/cicd-pipeline.md > 2절 순서 3 | 시스템 속성으로 스케줄러를 끄는 설정(`build.gradle`)이 어느 커밋에 들어가는지 적혀 있지 않습니다. 구현 커밋 안에 들어가는 것이 자연스럽지만, 새 `ReservationExpiryProperties`가 생기기 전에는 영향이 없어 순서 문제는 없습니다. | 선택 사항입니다. 구현 커밋에 `build.gradle` 변경이 포함된다고 한 줄 적으면 됩니다. | New |

> R-01 Reviewer note: `yeogi-batch/src/test/resources/`는 현재 없고, 설계도 `application.yaml` 시험 자원을 만들지 않는다고 못박았습니다(infrastructure-specification 2절, logical-components 시험 설정 행, cicd-pipeline 1절 표). 대안인 `yeogi-batch/build.gradle`의 `test` 작업 `systemProperty`는 실현 가능합니다. 루트 `build.gradle`의 `subprojects` 블록이 이미 `tasks.named('test')`에서 customer·host·admin에 `systemProperty`를 주고 있어 선례가 있습니다. 시스템 속성은 Spring Boot가 읽고, 이름 `yeogi.batch.reservation-expiry.enabled`는 그대로 바인딩됩니다. `@SpringBootTest(properties=…)`는 시스템 속성보다 우선하므로 주기 시험이 켤 수 있습니다. 현재 `yeogi-batch/build.gradle`에는 `test` 블록이 없어 추가만 하면 됩니다.

> R-02 Reviewer note: cicd-pipeline 2절에 `P6SPY_DB_URL`, `DB_USERNAME`·`DB_PASSWORD`, `SPRING_DATA_REDIS_DATABASE`, `SPRING_DOCKER_COMPOSE_ENABLED=false`, 마이그레이션 계정 변수가 모두 나열되었습니다. `scripts/verify.sh`의 `stage_spring`이 만드는 값(67~68행, 82~83행)과 일치합니다. 러너 `@MockitoBean` 줄은 러너를 지우는 구현 커밋에서 두 시험(특성 시험, `RoomGenerationJobTest`)과 함께 지운다고 명시되어, 컴파일이 깨지는 중간 커밋이 없습니다.

> R-03 Reviewer note: BA1 가정이 infrastructure-specification 2절에 적혔습니다. 가정은 기본값(enabled=true, initial-delay 0초)으로 실행, 작업 이름 `ReservationExpireJob`과 완료 로그에 의존, 대상 예약의 `created_at`을 20분 당김입니다.

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 파일 확인 (`yeogi-batch/src/test/resources`, `build.gradle`, `verify.sh`) | 시험 자원 디렉터리 없음, 루트 `test` 작업에 `systemProperty` 선례 있음, verify.sh가 `P6SPY_DB_URL` 등을 설정 | R-01~R-03 수정이 코드 현실과 일치합니다. |

### Summary

1차의 Critical(시험 자원 `application.yaml`의 main 설정 가림), Major(변경 전 실행의 환경 변수와 러너 `@MockitoBean` 제거 시점), Minor(BA1 가정)가 모두 해소되었고 수정으로 새로 생긴 문제는 없습니다. 개발자가 추가 질문 없이 구현할 수 있어 READY입니다.
