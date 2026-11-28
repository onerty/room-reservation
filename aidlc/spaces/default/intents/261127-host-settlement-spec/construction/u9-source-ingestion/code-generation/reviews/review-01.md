## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Minor | settlement-service/src/settlement/source_ingestion/ingest.py > retry_held, retry_held_for (호출: run_once의 retry_held_for(ctx)) | 첫 처리(process_row)는 DataError·IntegrityError를 그 사건만 UNEXPECTED_ERROR로 격리하지만(BR3.5), 보류 재시도 경로는 같은 오류를 분류하지 않습니다. 보류 사건 재시도 중 저장 오류가 나면 예외가 run_once 밖으로 나가 실행 전체가 롤백되고, 다음 주기에도 같은 보류 사건이 같은 오류를 내서 수집이 멈춥니다(독 사건 하나가 수집 전체를 막음). 일어날 가능성은 낮지만 BR3.5가 막으려던 바로 그 상황입니다. | retry_held_for에서 사건마다 DataError·IntegrityError를 잡아 그 보류 행을 MALFORMED(UNEXPECTED_ERROR)로 닫고 새 격리 행을 남기거나, 최소한 실행당 5건 한도와 같은 규칙을 적용하세요. 후속 단위로 넘기려면 code-summary.md "알려진 한계"에 기록하세요. | New |
| R-02 | Minor | settlement-service/src/settlement/source_ingestion/ingest.py > run_once 빈틈 기록 `for sequence in range(previous_scanned + 1, highest + 1)` | 순번이 크게 건너뛰면 빈틈 행을 순번마다 하나씩 만듭니다. 예를 들어 아웃박스 첫 순번이 매우 크거나 자동 증가 값이 크게 뛰면 한 실행에서 수백만 행을 메모리에 쌓고 삽입합니다. 또 롤백으로 생긴 EXPIRED 빈틈은 관리자가 확인하기 전까지 매 실행마다 outbox_by_sequences로 다시 조회됩니다. 정상 운영(자동 증가 간격 작음)에서는 문제가 없습니다. | 한 실행에서 만드는 빈틈 수에 상한을 두거나(초과하면 경고 로그와 함께 실행을 멈춤), 알려진 한계로 기록하세요. EXPIRED 빈틈 재조회가 늘어날 때의 비용도 함께 적으세요. | New |
| R-03 | Minor | settlement-service/src/settlement/source_ingestion/api.py > AttributionResolution(paidAt, checkOutDate) 및 admin.py > resolve_attribution | ATTRIBUTE 요청의 paidAt·checkOutDate는 값 범위를 제한하지 않습니다. 아주 이른 연도(예: 0001년)나 먼 미래 값은 UTC 변환 오버플로나 MySQL DATETIME·DATE 범위 오류(DataError)가 되어 400이 아닌 500으로 나갑니다. ADMIN 전용이고 데이터가 쓰이지는 않아 영향은 작습니다. | paidAt·checkOutDate에 허용 범위(예: 2000-01-01 이상, 9999 미만)를 검증해 400 VALIDATION_ERROR로 응답하세요. | New |
| R-04 | Minor | settlement-service/src/settlement/source_ingestion/api.py > resolve_quarantined_event | commissionRateVersionId를 주면 NO_COMMISSION_RATE 충돌이 아닌 RETRY에도 그 버전이 적용되고 rate_assigned_by가 남습니다. BR4.2는 이 값을 NO_COMMISSION_RATE 해결용으로 정의했습니다. 결제 시각에 유효한 버전이 이미 있는 사건에 관리자가 다른 버전을 넣으면 조용히 덮어쓰게 됩니다. 기록은 남으므로 감사는 가능합니다. | 대상 격리 행의 reasonCode가 NO_COMMISSION_RATE일 때만 버전 지정을 받고, 아니면 400을 돌려주세요. 또는 의도한 동작이면 rules.md와 README에 한 줄 명시하세요. | New |
| R-05 | Minor | scripts/e2e/run-e2e.sh > trap 'exit 143' TERM, 단계 5(pytest 서브셸) | 쉘은 포그라운드 자식이 끝날 때까지 TERM·INT 트랩을 미룹니다. 단계 5 중 TERM을 받으면 pytest가 끝난 뒤(생산자 신호를 최대 30초 기다릴 수 있음)에야 정리(스키마 삭제, 생산자 그룹 종료)가 실행됩니다. 정리 자체는 보장되므로 격리나 누수 문제는 아닙니다. | 위 지연을 스크립트 주석에 한 줄 적거나, 서브셸을 백그라운드로 띄우고 wait로 기다려 TERM 즉시 정리하도록 하세요(선택). | New |
| R-06 | Minor | settlement-service/pyproject.toml > addopts "-m 'not e2e'" 및 tests/e2e/test_skeleton.py | 명령줄에 `-m "not db"`처럼 -m을 따로 주면 addopts의 `not e2e`가 덮어써져 e2e 시험 6건이 실행됩니다. 환경 변수(SETTLEMENT_E2E_DIR)가 없으면 건너뛰지 않고 오류가 납니다(검토 중 `pytest -m "not db" tests`에서 6 errors 확인). 공식 명령(verify.sh)은 영향이 없습니다. | e2e 시험은 SETTLEMENT_E2E_DIR이 없으면 pytest.skip하는 대신 수집에서 제외되도록 conftest에서 처리하거나, unit-test-instructions.md에 `-m "not db and not e2e"`를 쓰라고 적으세요. 단계 3의 JUnit 검사가 건너뜀 0건을 보장하므로 skip으로 바꿔도 안전합니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| `uv run --directory settlement-service ruff check .` | All checks passed | 린트 위반 없음 |
| `uv run --directory settlement-service pytest -m "not db" tests -q --no-cov -p no:cacheprovider` | 168 passed, 6 errors(tests/e2e, 환경 변수 없음) | DB·e2e 없이 도는 단위 시험은 모두 통과. 오류 6건은 위 Minor(-m 덮어쓰기)이며 결함이 아니라 명령 조합 문제입니다. DB 대상 시험과 e2e는 지시에 따라 실행하지 않았고, code-summary.md의 verify.sh 종료 코드 0(Python 291건, 커버리지 95.04%, e2e 6건)과 기준선 회귀 0건 기록을 근거로 삼았습니다. |

### Summary

규칙 BR1~BR10과 엔티티, 잠금·저장점·오류 분류, 관리자 API의 ADMIN 전용·엄격 검증·사유 1~500자, 기존 스키마 쓰기 차단 훅과 스키마 이름 검증·인용, run-e2e.sh의 격리(`${VERIFY_DB_NAME}_e2e`와 `_e2e_stl`, 개발 스키마 거부, 트랩 정리, 프로세스 그룹 종료, JUnit 하한 검사)를 코드와 대조했고 Critical·Major 결함은 찾지 못했습니다. 시험은 단언이 실질적이며(상수 참 단언 없음, 광범위 예외 하나는 후속 단언이 있음) code-summary.md 표의 주장과 맞습니다. 기록된 "계획과 다른 점" 네 가지(생산자 시험 패키지, set -m 프로세스 그룹, quarantined_event 대리 키, 대사 성능 시험 준비)는 모두 수용할 만합니다. 남은 지적은 보류 재시도 경로의 독 사건 미격리, 빈틈 행 수 상한 없음, 관리자 입력 범위 검증, 수수료율 버전 지정 범위, TRAP 지연, -m 덮어쓰기 같은 Minor뿐이라 병합을 막지 않습니다.
