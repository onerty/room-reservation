## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/infrastructure-design/cicd-pipeline.md > 2절 끝단 간 2단계 | NFR 설계 리뷰 Major 2에 대한 답이 방향만 있고 구현자가 정해야 할 값이 비어 있습니다. (a) T를 넘기는 환경 변수 이름, 생산자 시험이 `DB_URL`(`${VERIFY_DB_NAME}_e2e` 스키마)·`SETTLEMENT_E2E_DIR`을 받는 방식이 없습니다. (b) 결과 예약 ID JSON의 파일명과 형식이 없습니다. (c) 새 시험의 JUnit 최소 건수가 없습니다("최소 건수 검사도 따로"뿐). 기존 `check_junit`은 건수를 숫자로 요구하므로 숫자가 있어야 합니다. (d) `yeogi-batch` 시험이 기동 Runner로 작업을 켜는지 `JobLauncher`로 직접 실행하는지 없습니다. 기본값이 꺼짐(`enabled=false`)이라 어느 쪽이든 시험이 켜는 방법이 필요합니다. (e) 기존 스크립트는 `./gradlew ... --rerun`으로 시험 결과 재사용을 막는데, 새 Gradle 호출에는 `--rerun` 언급이 없어 같은 상태에서 다시 돌리면 결과가 재사용되어 JUnit 파일이 그대로 남을 수 있습니다. (f) 새 단계가 `run-e2e.sh`의 어느 줄 뒤(기존 6절 결과 확인 뒤, 정리 `trap` 앞)에 들어가는지와, 새 단계 실패 시 종료 코드 처리가 없습니다. | 2절에 위 여섯 가지를 한 줄씩 적습니다: 환경 변수 이름 목록(T, DB_URL, SETTLEMENT_E2E_DIR), 결과 JSON 파일명, 새 시험의 JUnit 최소 건수, 작업을 켜는 방법(Runner 또는 JobLauncher), Gradle `--rerun` 사용, 삽입 위치와 실패 시 종료 코드. | New |
| R-02 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/infrastructure-design/cicd-pipeline.md > 1절 바뀌는 것, 2절 | 새 디렉터리 `settlement-service/tests/backfill_e2e/`가 `pyproject.toml`의 ruff 예외(`tests/e2e/**`는 S608 허용, `tests/db/**`는 S608 허용, 그 밖의 `tests/**`는 S608 미허용)에 들어 있지 않고, 기존 `tests/e2e/conftest.py`의 "환경 변수 없으면 건너뜀" 보호도 새 디렉터리에는 없습니다. 환경 변수 없이 `-m e2e`가 잘못 모이면 오류로 실패합니다. 둘 다 "바뀌는 것" 표에 없습니다. | 표에 `pyproject.toml` 예외 한 줄과 새 디렉터리의 `conftest.py`(건너뜀 보호)를 추가합니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/infrastructure-design/traceability.json | `upstream_ids`가 NFR7.90, NFR7.91, NFR7.92(시작·종료·건별 실패 로그)를 담지 않습니다. 요구사항은 26건인데 23건만 있습니다. NFR7.93만 포함되어 있고 monitoring-design은 "observability-design의 항목만 남긴다"고만 적어 위 세 건의 로그 시험(`SettlementBackfillFailureTest`/로그 캡처 시험)과 단계 FAILED 확인(BATCH_STEP_EXECUTION) 대상이 연결되지 않았습니다. NFR 설계 리뷰 R-05와 같은 누락이 인프라 설계로 이어졌습니다. | 추적표에 NFR7.90~NFR7.92를 추가하고, 대상은 monitoring-design의 Metrics 표와 cicd-pipeline 1절의 시험 이름으로 적습니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/infrastructure-design/cicd-pipeline.md > 2절 3~4항 | 2절 4항의 "대사 초기 반영 원천 수와 정산 수는 앞 단계에 초기 반영이 없으므로 그대로 비교"는 앞 단계 시나리오가 정말 초기 반영 거래를 만들지 않는다는 가정에 기댑니다. 기존 `tests/e2e` 시험(U9·U5·U6)이 `origin='BACKFILL'`을 만들지 않는다는 근거가 문서에 없습니다. 틀리면 이 단언이 깨집니다. | 근거를 한 줄 적거나(기존 시험이 BACKFILL 거래를 만들지 않음) 이 값도 전후 차이로 단언합니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/infrastructure-design/monitoring-design.md > Metrics | 이 작업은 한 번 실행이라 SLO를 두지 않는 것은 합당합니다. 다만 실패 지표(FAILED, `result=failed`)를 누가 언제 확인하는지(운영 절차의 확인 시점과 담당)가 없습니다. 로그는 앱 로그뿐이라 자동 알림이 없으므로 사람이 실행 직후 보는 절차가 곧 감시입니다. | README 운영 절차에 "실행 직후 확인할 것 3가지(작업 상태, 로그 종료 줄, 대사 비교)"를 한 줄로 명시하고 monitoring-design이 이를 가리키게 합니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 검증 도구 | 이 단계가 지정한 도구 없음. 직접 대조(빌드·DB 실행 없음) | `run-e2e.sh`, `verify.sh`, `yeogi-batch/build.gradle`, `pyproject.toml`, `application.yaml`을 읽어 대조했습니다. |

**대조 결과**

- 확인됨: `yeogi-batch/build.gradle`이 `yeogi.batch.reservation-expiry.enabled=false`를 시험 속성으로 두고, `ReservationExpireScheduler`는 그 속성으로 켜집니다. 문서의 "만료 스케줄러는 시험 속성으로 꺼져 있습니다"는 맞습니다. 배치 `spring.batch.job.enabled: false`, 시간대 UTC도 맞습니다.
- 확인됨: 기존 `run-e2e.sh`는 `tests/e2e`만 `-m e2e`로 돌리고(최소 9건), 새 시험이 `tests/backfill_e2e`에 따로 있으면 기존 시험이 다시 돌지 않습니다. 이전 리뷰의 (a)(c)(e)는 해소되었습니다. (b)(d)는 위 Major처럼 값이 비어 있습니다.
- 확인됨: Flyway V8·Alembic 0005를 만들지 않는다는 점은 `verify.sh`의 스키마 비교·이력 기대값과 충돌하지 않습니다. 정산 서비스 질의에 `{s}.` 접두사를 붙인다는 점은 이전 리뷰 R-04와 맞습니다.
- 확인됨: 격리 값(`yeogi_verify_u7`, 포트 오프셋 10, Redis DB 1)은 `verify.sh`의 Redis 1~15 규칙과 최근 단위의 기록과 같습니다.
- 이전 NFR 설계 리뷰의 Major 두 건: 지정 ID 사전 점검은 `LISTED_NOT_TARGET` 거부와 "알려진 한계" 절로 응답했습니다(합당). 끝단 간은 위 Major를 남기고 응답했습니다.
- 코드 변경 파일 목록, 병합·되돌리기(스키마 변경 없음, 사건은 되돌리지 않음), 병합 전 최신 통합 브랜치 병합과 Main 요청 목록은 현재 상태와 일치합니다.

### Summary

배포 단위가 없는 일회성 배치라 인프라는 설정 키, 실행 방식, 검증 파이프라인으로 충분히 설명되어 있고 기존 스크립트 구조와도 맞습니다. 남은 Major는 끝단 간 2단계의 환경 변수·JSON·건수·`--rerun`·삽입 위치 같은 구현 값이 비어 있는 점 하나이고, 나머지는 Minor입니다(Major 1건이라 READY).
