## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/infrastructure-design/cicd-pipeline.md > 2절 단계 2 정리 순서 | 정리는 "Java 생산자 종료 → 스키마 삭제"로만 적혀 있습니다. `$!`는 Gradle 클라이언트이고 시험 작업 JVM과 데몬은 별도 프로세스입니다. 클라이언트만 죽이면 작업 JVM이 남을 수 있습니다. 스레드 X는 정산 아웃박스 표에 커밋 안 된 트랜잭션을 열고 있습니다. 그 사이 `DROP DATABASE`는 메타데이터 잠금을 기다리며 멈출 수 있습니다. 기본 `lock_wait_timeout`은 사실상 무제한입니다. 정리 때문에 CI가 멈추거나 격리 스키마가 남을 수 있습니다. | 정리에 다음을 명시합니다. 프로세스 그룹 또는 자식 전체를 종료하고 종료를 기다립니다. 스키마 삭제 세션에 짧은 `lock_wait_timeout`을 줍니다. 삭제가 실패하면 종료 코드를 1로 합니다(`verify.sh` 방식). 실패 시 Gradle 데몬 정리 여부(`--no-daemon` 또는 `--stop`)를 정합니다. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/infrastructure-design/cicd-pipeline.md > 2절 단계 5·6 (결과 확인) | "건너뜀 0"을 확인한다고 하지만 방법이 없습니다. JUnit XML 경로, 파싱 도구, pytest 결과 출력(`--junitxml`)이 적혀 있지 않습니다. 이 확인이 Java 생산자가 `@EnabledIfEnvironmentVariable`로 단계 1에서 조용히 건너뛰는 것에 대한 유일한 안전장치입니다. 또 `phase1.ready`를 최대 180초 기다리는 동안 생산자의 생존을 보지 않습니다. Java가 기동에 실패하면(Redis 없음, 컴파일 오류 등) 3분을 헛기다린 뒤 원인 없이 실패합니다. | 확인 방법을 정합니다. 예: `yeogi-customer/build/test-results/test/TEST-*SettlementE2eProducerTest.xml`의 `tests`·`skipped`·`failures` 속성, `pytest --junitxml`. 파싱은 `python3`로 합니다. 대기 루프에서 `kill -0 $producer_pid`로 생산자 조기 종료를 감지합니다. 환경 변수 이름과 `matches` 조건도 적습니다. | New |
| R-03 | Minor | cicd-pipeline.md > 2절 이름 정의, scripts/verify.sh `stage_spring` | `VERIFY_DB_NAME`의 기본값 지정과 `export`는 서브셸 `stage_spring( … )` 안에서 일어납니다. 바깥 `stage_e2e`에서는 변수가 없을 수 있고, `set -u` 아래에서는 `E=${VERIFY_DB_NAME}_e2e`가 오류가 됩니다. | `run-e2e.sh`가 `VERIFY_DB_NAME=${VERIFY_DB_NAME:-yeogi_verify}`와 `^yeogi_verify...` 검사를 스스로 다시 하도록 적습니다. 길이 상한은 `_e2e_stl` 접미사(8자)를 반영합니다. | New |
| R-04 | Minor | cicd-pipeline.md > 2절 단계 3·5 (준비, 실행 환경) | 접속 방법이 빠져 있습니다. `.env` 읽기, `mysql_cli` 사용(`source scripts/migration/mysql-cli.sh`), 비밀번호 URL 인코딩을 한 `mysql+pymysql://` 주소 만들기가 없습니다. Alembic이 읽는 `SETTLEMENT_MIGRATION_DB_URL`도 없습니다(`migrations/env.py`). `verify-settlement.sh`가 가진 로직과 중복됩니다. | 공통 함수로 빼거나 `run-e2e.sh`에서 위 단계를 명시합니다. ES에 `SETTLEMENT_DB_URL`과 `SETTLEMENT_MIGRATION_DB_URL`을 모두 내보냅니다. | New |
| R-05 | Minor | cicd-pipeline.md > 2절 단계 4 (Java 생산자) | 생산자가 `@SpringBootTest`라 MySQL 외에 Redis(`localhost:6379` 고정)가 필요합니다(CustomerTokenFlowTest 주석). 이 사전 조건이 CI 설명과 로컬 사전 점검에 없습니다. 또한 `SettlementEventRecorder.record`는 사건 UUID만 돌려주므로 순번 s1, s2, 롤백 순번은 같은 트랜잭션 안에서 `SELECT`로 읽어야 합니다. X가 Y보다 먼저 삽입하도록 하는 동기화(래치)도 적혀 있지 않습니다. | Redis 사전 점검(없으면 즉시 종료 코드 2)과 순번 조회 방법, X 삽입 완료 신호 후 Y 시작을 적습니다. | New |
| R-06 | Minor | cicd-pipeline.md > 2절 단계 5.3, 5.5 (기대값) | "확정 위치는 s1 아래"는 정확하지 않습니다. 롤백 순번이 s1보다 앞이므로 1회 실행 뒤 확정 위치는 롤백 순번 아래여야 합니다. 빈틈 대기 2초도 1~2회 사이 간격이 길어지면 s1이 EXPIRED가 될 수 있습니다. 이 경우에도 RESOLVED가 되므로 최종 단정은 유지되지만, 1회 단정 시점은 시간에 민감합니다. | 확정 위치 기대값을 "롤백 순번 미만"으로 고칩니다. 단정은 최종 상태 중심으로 하고, 신호 대기 폴링 간격(예: 0.2초)을 적습니다. | New |
| R-07 | Minor | cicd-pipeline.md > 1절 `pyproject.toml`, 단계 5 | 기본 실행에서 `e2e`를 제외하는 방법(예: `addopts`에 `-m "not e2e"`)과 `-m e2e`가 이를 덮어쓴다는 점이 적혀 있지 않습니다. 단계 2의 `--cov-fail-under=80`이 e2e 시험 때문에 흔들리지 않는지도 알 수 없습니다. | 선택한 방식과 단계 2 80% 하한에 e2e를 포함하지 않는다는 점을 적습니다. | New |
| R-08 | Minor | cicd-pipeline.md > 2절 전체, .github/workflows/main.yml | CI는 MySQL 8.4만 씁니다(`mysql:8.4`). 이 단위의 명세는 8.0.41(검증)이라고 하지만 단계 3을 8.0에서 어떻게 확인하는지 없습니다. 또 이 워크플로우는 `feature-try-ai-dlc` 대상 PR에서 돌지 않아 단계 3은 로컬 `verify.sh`와 `dev` PR에서만 실행됩니다. 자동 증가 순번 소비·늦은 커밋 가정은 8.0과 8.4 모두에서 확인해야 합니다. | 단위 확인 때 8.0.41·8.4 각각에서 단계 3을 실행해 출력을 붙인다고 적고, CI 범위(`dev` PR)를 명시합니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| sensors (traceability.json) | PASS (dispatch 설명) | 추적 정보는 일관됩니다. |
| 코드 대조 | verify.sh `stage_e2e`는 아직 자리표시자, `scripts/e2e/` 없음, pyproject에 `e2e` 마커 없음 | 계획된 신규 변경과 일치합니다. 위 Major 2건은 이 기준으로 작성했습니다. |

### Summary

단계 3의 구조(격리 스키마 쌍, 파일 신호, 늦은 커밋과 롤백 순번, 건너뜀 검사)는 실행 가능합니다. 다만 정리 순서(작업 JVM과 열린 트랜잭션이 `DROP DATABASE`를 막을 수 있음)와 건너뜀·실행 여부를 실제로 확인하는 방법이 구체적이지 않아 Major 2건입니다. 나머지는 Minor이며 코드 생성 때 보완하면 구현할 수 있습니다.
