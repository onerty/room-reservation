## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/infrastructure-design/cicd-pipeline.md > 2. 성능 시험 | 전체 규모(10만 건, 10분) 실행은 `SETTLEMENT_PERF_FULL=1`일 때만 돌고, "단위 확인 전에 한 번 실행해 code-summary에 남긴다"는 문장 외에는 이를 강제하는 장치가 없습니다. 기본 검증(`verify.sh`)은 축소판(1만 건, 1분)만 돌려 초록불이 되고, traceability.json은 NFR1.4를 `OK`로 적습니다. 전체 규모를 안 돌려도 NFR1.4가 통과로 보이는 조용한 생략이 가능합니다. 축소판 상한 1분은 10만 건의 비례값이지만 `WITH RECURSIVE` 데이터 규모에 따라 비선형(인덱스, 정렬)으로 늘 수 있어 축소판 통과가 전체 통과를 보장하지 않습니다. 전체 규모 실행 명령(어느 스키마, `verify-settlement.sh`가 `SETTLEMENT_PERF_FULL`을 그대로 넘기는지)도 적혀 있지 않습니다. | (1) 축소판 출력에 `[perf] ... scaled(1/10)`처럼 규모를 찍어 NFR1.4 충족으로 세지 않는다고 적습니다. (2) 전체 규모 실행을 단위 완료 조건으로 못 박습니다: 실행 명령(`SETTLEMENT_PERF_FULL=1 ./scripts/verify-settlement.sh` 등, 격리 스키마 `yeogi_verify_u10_stl`)과 측정값 기록 위치(code-summary와 PR 본문)를 쓰고, 기록이 없으면 NFR1.4는 `PARTIAL`로 둡니다. (3) traceability의 NFR1.4(와 NFR1.5)를 "축소판 매 검증 + 전체 규모 1회 기록"으로 정확히 표기합니다. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/infrastructure-design/traceability.json > coverage (NFR6.26~6.29, NFR3.11, NFR1.5, NFR1.6, NFR2.2, NFR7.39, NFR7.40) | 여러 항목의 target이 설계 문서에 없는 내용을 가리킵니다. 예: NFR6.26/6.27/6.29/6.28의 "cicd-pipeline 1: API 권한·호스트 권한·입력 검증·이력 시험", NFR3.11 "동시성 시험"은 cicd-pipeline 1절에 해당 시험 설명이 없습니다(1절은 "pytest 전체"만 말합니다). NFR1.5 "재생성 비교"와 NFR1.6은 2절에 한 줄도 없습니다(2절은 NFR1.4 규모만 기술). NFR7.39·7.40은 "SLIs 확정 응답"·"Metrics 반영 작업"으로 적혀 있지만 monitoring-design에는 측정 기준만 있고 어떤 시험이 단정하는지 없습니다. 모두 `OK`로 표기돼 완전성이 과장됩니다. | 각 항목의 target을 실제로 존재하는 절에 맞게 고치거나, cicd-pipeline에 해당 시험 범주(권한, 입력 검증, 이력, 동시성, 재생성 비교 1.5, 반영 1,000건 1.6)를 한 줄씩 추가합니다. 근거 문서가 없는 항목은 `OK` 대신 `GAP`으로 표기합니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/infrastructure-design/cicd-pipeline.md > 1. 검증 스크립트(격리 값) | `VERIFY_REDIS_DB`는 현재 `scripts/` 어디에도 없습니다(`BASELINE_REDIS_DB`만 있음, #51 이후라는 전제). 또 project.md의 Worker 배정 값은 Feature가 `BASELINE_REDIS_DB=0`인데 이 문서는 1이라 서로 어긋납니다. 0은 `run-scenarios.sh`가 `localhost:6379` DB 0과 겹치면 RD1을 BLOCKED로 처리합니다. U10 정산 서비스 자체는 Redis를 쓰지 않으므로 값은 기준선 키트에만 영향을 줍니다. | 구현 시점에 `VERIFY_REDIS_DB`가 머지돼 있지 않으면 `BASELINE_REDIS_DB`만 쓴다고 조건을 적고, 1과 0 중 어느 값이 정답인지(project.md와 일치) 한 곳에 정리합니다. 격리 스키마(`yeogi_verify_u10`, 포트 오프셋 10)는 기존 스크립트와 호환돼 문제없습니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/infrastructure-design/cicd-pipeline.md > 3. 시험 데이터와 정리 | 기존 `tests/db/conftest.py`는 `_U9_TABLES`를 먼저 지웁니다. U10이 `source_transaction_id`·`source_refund_id`에 외래 키를 걸기 때문에(entities.md) U10 표를 U9 표보다 먼저, 수수료율 버전 삭제 전에 지워야 합니다. 문서는 U10 내부 순서만 적고 U9·수수료율과의 상대 순서가 모호하며, `settlement_lock`의 `statement_jobs` 행 유지도 언급이 없습니다. 0003 `downgrade`도 외래 키 역순 삭제와 `DELETE ... WHERE name='statement_jobs'`가 필요하다는 말이 없습니다(0002는 이 방식). | "U10 표 → 기존 U9 표 → 수수료율 버전" 순서, `settlement_lock` 행 유지, 0003 downgrade의 역순 삭제를 명시합니다. 마이그레이션 파괴 문장 검사가 downgrade의 `DROP`/`DELETE`를 허용하는 기존 방식(0002)과 같다는 점도 확인해 적습니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u10-settlement-statement/infrastructure-design/infrastructure-specification.md > 2. 환경 변수 | 시작 시 설정 오류로 멈춘다고 했지만 `true/false` 외 값("1", "yes", 빈 문자열), 정수가 아닌 주기, 시간대 없는 `SETTLEMENT_OPERATION_STARTED_AT`를 어떻게 처리하는지 안 적었습니다. 시험이 짧은 주기를 쓸 수 없다는 점(최소 60초)도 주기 작업 시험 방식(직접 호출)에 대한 언급이 없습니다. | 엄격 파싱(알 수 없는 값은 오류), 정수 범위 위반과 시간대 없는 시각은 오류라고 쓰고, 이를 확인하는 설정 시험을 cicd-pipeline에 추가합니다. 주기 작업 시험은 함수를 직접 호출한다고 명시합니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 읽기 확인(`scripts/verify-settlement.sh`) | 모든 환경 변수를 export하므로 `SETTLEMENT_PERF_FULL` 전달은 가능. 격리 스키마 `${VERIFY_DB_NAME}_stl`은 개발·운영 스키마와 대소문자 무시 비교로 차단됨 | 개발 스키마 유출 위험은 낮음 |
| 읽기 확인(`pyproject.toml`) | `perf` 표시는 있고 `-m 'not e2e'`만 제외 | 축소판 perf는 기본 실행에 포함됨. 전체 규모는 환경 변수 방식이라 강제 장치 필요 |
| 읽기 확인(`scripts/`, grep) | `VERIFY_REDIS_DB` 없음, `BASELINE_REDIS_DB` 있음 | Minor 지적 근거 |
| 읽기 확인(0002 마이그레이션, 기존 conftest) | 잠금 행 삽입·downgrade 삭제 패턴 존재, 정리 목록은 U9 표 중심 | U10 표 선행 삭제가 필요 |

### Summary

U10은 새 인프라 없이 같은 서비스·스키마를 쓰고 격리 스키마, 비밀값 없음, 만들기만 하는 0003, 기존 스크립트와의 호환은 건전합니다. 다만 성능 전체 규모 실행이 강제되지 않아 NFR1.4가 축소판만으로 통과처럼 보일 수 있고(Major), traceability가 설계에 없는 시험을 가리켜 완전성이 과장됐습니다(Major). 두 Major는 문서 수정으로 해결되며 Major가 2건 이하이고 Critical이 없어 READY로 판정하지만, 단위 확인 전에 위 두 가지를 반영해야 합니다.

**READY**
