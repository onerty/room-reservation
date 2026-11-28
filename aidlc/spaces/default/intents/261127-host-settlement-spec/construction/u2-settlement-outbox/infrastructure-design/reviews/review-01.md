## Review

**Verdict:** NOT-READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-28T16:01:22Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Critical | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u2-settlement-outbox/infrastructure-design/cicd-pipeline.md > 1절 "바뀌는 것" 표, 2절 | V3를 추가하면 `yeogi-migration/src/test/java/com/onerty/yeogi/migration/MigrationTest.java`도 반드시 깨집니다. 이 테스트는 빈 스키마에서 `migrationsExecuted`가 3, 표 개수가 22, 이력 `version IN ('1','1.1','2')`가 3건, 기존 DB 기준선 후 `migrationsExecuted`가 2라고 고정해 두었습니다. V3가 들어가면 각각 4, 23, 4건(V3 미포함), 3이 됩니다. 문서는 깨지는 곳으로 `verify.sh`의 Flyway 이력 문자열만 적었고, 이 테스트는 변경 목록에 없습니다. `verify.sh` 7단계의 `./gradlew test`에서 실패합니다. 변경 목록대로 구현하면 검증이 통과하지 못합니다. | 1절 변경 표와 2절에 `MigrationTest.java`의 고정 기대값(마이그레이션 실행 수 3→4, 표 개수 22→23, 이력 버전 집합에 3 추가, 기준선 후 실행 수 2→3)을 고치는 항목을 추가하세요. 정당화 문장은 `verify.sh`와 같은 방식으로 쓰세요. 이 경우 3절 6~7단계에도 영향 범위를 적으세요. 그리고 `traceability.json`에 해당 항목을 반영하세요. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u2-settlement-outbox/infrastructure-design/cicd-pipeline.md > 1절 마지막 행(`.github/workflows/main.yml` 바꾸지 않음), 3절 | `main.yml`의 `pull_request` 트리거는 `main`, `dev`만 대상이고, 주석에 "feature-try-ai-dlc 대상 단위 PR은 로컬 verify.sh·기준선 키트로 검증하고 CI를 생략"한다고 적혀 있습니다. 그런데 문서는 "CI는 이미 `./scripts/verify.sh`를 실행함"이라고만 써서 이 단위 PR에서 CI가 돈다고 읽힙니다. 실제로 이 단위의 게이트는 작성자가 로컬에서 돌린 `verify.sh` 결과뿐이며, 최종 CI는 `feature-try-ai-dlc`→`dev` 통합 PR에서야 실행됩니다. 위 Critical 같은 누락이 이 단위 PR 단계에서는 CI에 잡히지 않습니다. | 1절과 3절에 "이 단위 PR은 CI를 거치지 않고 로컬 `verify.sh` 전체 통과가 게이트"라고 명시하세요. 로컬 실행 결과(통과 로그 요약)를 PR에 남기는 절차를 한 줄 더하세요. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u2-settlement-outbox/infrastructure-design/traceability.json > NFR7.4, NFR7.6 | 두 항목이 `OK`인데 근거는 "목록만 기록", "설정 안 바꿈"입니다. 이 단위가 확인하는 것이 아니라 문서 메모일 뿐입니다. | 상태를 `N/A` 또는 "문서화만"으로 구분하고, 실제 적용 책임 단위나 운영 국면 이월을 근거에 적으세요. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u2-settlement-outbox/infrastructure-design/cicd-pipeline.md > 3절 7단계, 1절 `testKst` 행 | `testKst`는 `UtcStorageTest` 한 클래스만 고정하는 `filter`를 가집니다. 문서는 "시간대 테스트 클래스 추가"라고만 하고, 추가될 클래스가 `@SpringBootTest`로 커밋까지 하는 비롤백 테스트일 때 같은 검증 스키마에 남는 행이 `UtcStorageTest`(`@Transactional`)와 다르게 다뤄지는 점, 두 JVM에서 같은 DB를 쓸 때의 순서(`mustRunAfter`만 있음)를 다루지 않습니다. | 시간대 테스트가 커밋하는지, 자기 행을 어떻게 정리하는지(검증 스키마는 종료 시 DROP됨) 한 줄로 적으세요. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 코드 대조(`scripts/verify.sh`, `compare-schema.sh`, `migration-only-tables.txt`, `check-destructive.sh`, `yeogi-common/build.gradle`, `main.yml`, `MigrationTest.java`) | `verify.sh` 이력 문자열, 비교 제외 목록, `testKst` 필터, 파괴적 SQL 검사 설명은 사실과 일치. `MigrationTest.java`의 고정 기대값(3, 22, 2)은 문서에 없음 | 첫 번째 Critical의 근거. 나머지 주장은 확인됨 |

### Summary

CI/CD 설계는 대부분 실제 스크립트와 맞지만, V3 추가로 반드시 깨지는 `yeogi-migration`의 `MigrationTest` 고정 기대값이 변경 목록에서 빠졌고, 이 단위 PR은 CI를 거치지 않는다는 점도 적혀 있지 않습니다.
