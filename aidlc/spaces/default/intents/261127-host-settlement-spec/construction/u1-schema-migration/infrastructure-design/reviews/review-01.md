## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-28T07:39:41Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u1-schema-migration/infrastructure-design/cicd-pipeline.md > 2절 CI 워크플로 변경, 1절 단계 8 | CI의 테스트 단계를 `./scripts/verify.sh`(내부 `./gradlew test`)로 바꾸고 `feature-try-ai-dlc` PR에도 CI를 걸지만, 서비스 컨테이너는 MySQL뿐입니다. `yeogi-customer`의 `YeogiCustomerApplicationTests`는 `@SpringBootTest`이고 customer는 `redisson-spring-boot-starter`를 쓰며 `RedissonConfig`가 `localhost:6379`를 고정합니다. CI에 Redis가 없어 이 컨텍스트 테스트가 실패할 수 있는데, 문서는 이를 다루지 않습니다. | CI의 customer 컨텍스트 테스트가 Redis 없이 통과하는지 확인합니다. 통과하지 못하면 워크플로에 Redis 서비스(`redis:7.4`)를 추가하거나, 해당 테스트를 기존 문제로 분리하고 근거를 적습니다. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u1-schema-migration/infrastructure-design/cicd-pipeline.md > 3절 기준선 키트 (`start-apps.sh` 변경) | `scripts/baseline/env.sh`가 `SPRING_BATCH_JDBC_INITIALIZE_SCHEMA=always`를 전역으로 export합니다. U1의 V2가 Spring Batch 메타 테이블을 먼저 만들어 두므로, batch 실행 때 Spring의 스키마 초기화(`CREATE TABLE`, `IF NOT EXISTS` 없음)가 "이미 존재" 오류로 실패할 수 있습니다. 문서는 `start-apps.sh`에 마이그레이션을 먼저 실행하도록 바꾼다고만 하고 이 변수는 다루지 않습니다. 또 `reset.sh`가 스키마를 비운 뒤 마이그레이션을 다시 실행해야 한다는 순서도 없고, `bootJar` 대상에 `yeogi-migration`을 넣는다는 말도 없습니다. | 기준선 키트 변경 목록에 `SPRING_BATCH_JDBC_INITIALIZE_SCHEMA` 제거 또는 `never`로 바꾸기, `bootJar`에 `yeogi-migration` 추가, reset 후 마이그레이션 실행 순서를 명시합니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u1-schema-migration/infrastructure-design/cicd-pipeline.md > 1절 단계 4, 7 | 격리 스키마를 만들고 `mysqldump`·`information_schema`를 조회하는 실행 수단이 정해져 있지 않습니다. 로컬 키트는 `docker exec`로 컨테이너(`room-reservation-fork-mysql-1`)에 접속하고, CI 서비스 컨테이너는 이름이 달라 호스트의 mysql 클라이언트가 필요합니다. 경로 B(customer 앱 `ddl-auto=update`)가 쓸 두 번째 스키마의 이름과 정리도 없습니다. | verify.sh가 로컬과 CI에서 SQL을 실행하는 방식(JDBC, 호스트 클라이언트, docker exec 중 하나)과 경로 B 스키마 이름·정리를 명시합니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u1-schema-migration/infrastructure-design/cicd-pipeline.md > 1절 단계 8, UTC 입력 | 입력 방법을 (a) `Payment.paidAt`과 (b) `DateTimeProvider` 고정 중 하나로 정하지 않고 "또는"으로 둡니다. `Payment.paidAt`은 코드상 setter가 있어 (a)가 가장 단순합니다. 또 "두 번 실행"이 전체 테스트인지 UTC 테스트만인지 불분명하고, 같은 Gradle 테스트 작업을 두 번 부르면 up-to-date로 건너뛸 수 있습니다. | (a)를 기본으로 정하고, JVM 시간대별로 별도 테스트 작업(또는 `--rerun`)을 쓰며 대상은 UTC 테스트만임을 적습니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u1-schema-migration/infrastructure-design/cicd-pipeline.md > 1절 단계 3, 5 | `P6SPY_DB_URL` 변환 규칙은 단계 3에서 정했으나, 값이 이미 있을 때는 어느 쪽을 기준으로 바꾸는지 모호합니다. 기준선 키트는 항상 `DB_URL`에서 파생합니다. 파괴적 구문 검사는 `ALTER TABLE … MODIFY/CHANGE`(타입 축소)와 `REPLACE INTO`는 잡지 못합니다. | 항상 격리된 `DB_URL`에서 파생한다고 못박습니다. 검사 범위의 한계를 명시하거나 `MODIFY`·`CHANGE`를 경고 대상에 추가합니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| (없음) | 해당 없음 | 코드와 설정을 직접 읽어 확인했습니다. 이전 NFR Design 검토의 지적(`createdAt` 입력, 동등성 비교 항목, CI 문서 불일치, DB_URL 변환, 다중 줄 파괴 구문, host 컨텍스트 테스트)은 cicd-pipeline.md에서 실질적으로 해소되었습니다. |

### Summary

이전 검토의 Major와 Minor 지적은 대부분 해소됐습니다. 남은 위험은 CI에 Redis가 없어 customer 컨텍스트 테스트가 실패할 수 있다는 점과, 기준선 키트의 Spring Batch 스키마 초기화 설정이 V2와 충돌할 수 있다는 점입니다. 둘 다 설계 수정이 아니라 명세 보강으로 풀 수 있어 READY로 판단합니다.
