## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/infrastructure-design/cicd-pipeline.md > 4. 특성 테스트의 실행 기록 | 변경 전 동시성 테스트 실행(2번)을 어디에 어떻게 남기는지 정해져 있지 않습니다. 테스트 파일을 커밋하지 않으므로 "10회 중 N회 실패"는 나중에 검증할 수 없는 주장이 됩니다. `verify.sh`는 끝날 때 격리 스키마를 지우기 때문에, 변경 전 실행에 쓸 Flyway 적용 스키마를 만드는 방법도 없습니다. 또 `verify.sh`를 쓰면 untracked 테스트 파일이 변경 전 전체 테스트와 커버리지 단계에 섞입니다. | 기록 위치를 정합니다(예: 단위 기록 또는 PR 본문에 명령, 날짜, 기준 커밋 해시, 테스트 파일 해시, 실패 횟수와 출력 일부). 변경 전 스키마는 `VERIFY_DB_NAME`과 `bootRun`으로 직접 만들거나 변경 전 커밋의 임시 worktree에서 실행한다고 적습니다. 그 실행에는 `verify.sh`를 쓰지 않는다고 명시합니다. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/infrastructure-design/cicd-pipeline.md > 2. 기존 DB 기준선 경로, 3. 열 위치 | 두 스키마 비교가 의미를 가지려면 V5의 외래 키·인덱스 이름이 Hibernate가 만든 `FK<해시>` 이름과 같아야 하고, `AFTER` 위치가 Hibernate 열 순서와 같아야 합니다. 그런데 이 문서는 둘 다 "Code Generation에서 정한다"고만 합니다. 첫 비교가 이를 잡아내기는 하지만, 이름을 얻는 방법이 없으면 구현자가 추측해야 합니다. 이름은 두 비교 모두에서 엔티티와 V5가 같아야 한다는 점이 핵심인데도 설계가 정하지 않았습니다. 열 순서 추정(`cancel_type`은 `updated_at` 뒤, 두 참조 열은 `version`과 `room_type_id` 사이)은 V1 `reservation`의 알파벳순 배치와 맞으므로 방향은 옳습니다. | 이름을 얻는 절차를 적습니다(Hibernate 기준 스키마에서 `SHOW CREATE TABLE reservation`으로 실제 FK·인덱스 이름과 열 순서를 읽어 V5에 그대로 옮기고, 엔티티에는 `@JoinColumn` 이름 고정을 쓰지 않는다 등). 그리고 MySQL 8.0.41과 8.4 둘 다에서 첫 비교가 통과해야 한다고 완료 조건에 넣습니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/infrastructure-design/cicd-pipeline.md > 5. 병합 순서와 충돌 | "Bugfix #18·#19는 U4보다 먼저 머지됩니다"라고 미래형으로 적었지만 둘은 이미 `origin/feature-try-ai-dlc`에 머지됐습니다(PR #44, #45). 현재 브랜치는 그 뒤에 있고, 병합할 변경이 `yeogi-customer`의 auth·security 파일과 `scripts/baseline/run-scenarios.sh`(3줄)에 있습니다. 후자는 "`scripts/baseline/`은 바꾸지 않습니다"라는 서술과 충돌하지는 않지만, 병합 후 RS 기대를 다시 확인해야 합니다. 보안 파일을 U4가 바꾸지 않는다는 점(NFR7.15)은 diff로 확인되어 충돌 위험은 낮습니다. | 문장을 "이미 머지됨(PR #44, #45)"으로 고치고, 최신 `origin/feature-try-ai-dlc` 병합 후 `verify.sh`와 기준선 키트를 다시 돌린다고 적습니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/infrastructure-design/cicd-pipeline.md > 2. 기존 DB 기준선 경로 | 되돌리는 SQL의 안전장치가 불충분합니다. 순서(외래 키 → 인덱스 → 열)는 맞지만, 파일 문장이 스키마 이름 없이 쓰이므로 `verify.sh`가 반드시 `$hibernate_schema`를 선택해 실행해야 하고, 다른 스키마(특히 `$VERIFY_DB_NAME`나 개발 스키마)에서 돌지 못하게 하는 방법이 없습니다. 지우기 전에 되돌려진 열이 실제로 사라졌는지 확인하는 단계도 없어, 두 번째 비교만이 유일한 검증입니다. | `verify.sh`가 `mysql_cli "$hibernate_schema" < 파일`로만 실행하고 파일에는 스키마 한정자를 넣지 않는다고 적습니다. 파일 상단 주석으로 격리 스키마 전용임을 밝히고, `post-baseline-entity-tables.txt`처럼 `scripts/migration/README.md`에 이 절차를 추가합니다(현재 README는 이 경로를 설명하지 않습니다). | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/infrastructure-design/cicd-pipeline.md > 1. 바뀌는 것 (MigrationTest) | MigrationTest 기대 변경 목록은 실행 수, 버전 집합, 기준선 후 실행 수, 복사 목록, 새 열 테스트까지 맞습니다. 다만 기존 `GROUP_CONCAT` 제약·인덱스 단언이 `reservation`의 새 외래 키·인덱스를 포함하는지, 그리고 표 개수 단언(25)이 그대로인지 확인하라는 항목이 없습니다. V5는 표를 추가하지 않으므로 25는 유지되어야 합니다. | 목록에 "표 개수 25 유지, 기존 제약·인덱스 단언이 영향받는지 확인"을 한 줄 추가합니다. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/infrastructure-design/infrastructure-specification.md > Deployment 되돌리기 | 앱만 되돌려도 동작한다는 주장은 새 열이 모두 nullable이고 기존 코드가 열을 채우지 않아도 되므로(entities.md 99~101행) 성립합니다. 다만 되돌린 이전 앱이 만든 예약은 귀속·취소 유형이 비어 있어 이후 U5·U6 정산에서 누락 상태가 되는 점은 언급이 없습니다. | 롤백 뒤 생긴 예약은 귀속이 비어 있다는 한계를 한 줄로 남깁니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| traceability / upstream-coverage sensors | PASS (reported by dispatcher) | 참조 ID가 모두 해소됨 |
| `scripts/verify.sh` 구조 읽기 | 표 삭제 루프 뒤, 기준선 `bootRun` 앞이 되돌림 삽입 지점으로 올바름. 이력 기대값 두 곳에 `5:SQL:1` 추가가 필요함 | 설계와 일치. 실행은 하지 않음(구현 전이라 V5가 없음) |
| `check-destructive.sh` | 대상은 마이그레이션 디렉터리 `*.sql`뿐 | 되돌림 SQL이 검사 대상 밖이라는 설명은 맞음 |

### Summary

V5 + 격리 스키마 전용 되돌림 방식은 첫 비교(신규 Flyway 대 Hibernate)와 두 번째 비교(기준선 경로 대 신규 Flyway)를 모두 의미 있게 유지하고, 순서와 롤백 서술도 맞습니다. 다만 FK·인덱스 이름과 열 위치를 얻는 절차, 변경 전 동시성 테스트 실행의 기록 위치와 스키마 준비 방법이 비어 있어(Major 2건, 한도 이내) 보완이 필요하며, #18·#19는 이미 머지된 상태로 바로잡아야 합니다.
