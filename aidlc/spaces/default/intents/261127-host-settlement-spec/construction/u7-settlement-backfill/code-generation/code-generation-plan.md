# 코드 생성 계획: U7 u7-settlement-backfill

## Summary

- Builds: 기존 예약을 정산에 넘기는 일회성 배치 작업(기본 꺼짐)과 U9 변경 두 곳(대사 대상 수, 운영 시작 전 환불 검사). 결제 COMPLETED 대상은 모두 확인 필요로 보내고(Q3 A) 관리자가 지정해야 정산됩니다
- Touches: yeogi-batch `backfill`(새 패키지), `yeogi-batch/README.md`(새 파일, 운영 절차), settlement-service `source_ingestion/source.py`·`handlers.py`, `scripts/e2e/run-e2e.sh`, `settlement-service/pyproject.toml`(시험 폴더의 ruff 예외). 스키마 변경 없음
- Tests: 배치 시험 클래스 8개(판정, 흐름, 작업, 동시성, 실패, 성능, 절차 조회문, 끝단 간 생산자) 약 42건, 정산 서비스 DB 시험 약 5건, 끝단 간 시험 4건, 기존 시험 전체와 기준선 키트

## 근거

> 근거 문서:
> - `construction/u7-settlement-backfill/functional-design/`(functional-spec, rules, entities, functional-design-questions, reviews)
> - `nfr-requirements/`, `nfr-design/`, `infrastructure-design/`(전체와 reviews)
> - `inception/contract-design/contract-summary.md`, `inception/requirements-analysis/requirements.md`(FR23), `inception/units-generation/unit-of-work.md`(U7), `inception/delivery-planning/bolt-plan.md`(B7)
>
> 사용자 스토리 단계는 실행하지 않았으므로 요구사항(FR, NFR)과 업무 규칙(BR)으로 추적합니다.

## 승인할 때 확인할 점

1. **COMPLETED 대상은 모두 확인 필요**(Q3 A): U5 이전 취소는 저장되지 않아 정상 예약과 구분할 수 없으므로, 결제 완료 사건이 없는 COMPLETED 건은 CANCEL_UNCERTAIN으로 보냅니다. 관리자가 시스템 밖 기록을 확인하고 지정하기 전에는 지급되지 않습니다. 초기 반영 대상 대부분을 한 건씩 지정해야 합니다. 자동으로 확정되는 것은 취소와 환불이 기록된 건뿐입니다.
2. **U9 변경**(Q2 A): 계약 1.1·1.3절과 U9 규칙의 문구는 이 PR에서 바꾸지 않고, 고칠 문장을 PR 본문에 적어 Main에 요청합니다.
3. **관리자 지정의 정확성**: T 이후 U5로 취소된 건을 전액 환불로 지정하면 보류 환불이 REFUND_EXCEEDS_PAYMENT 충돌이 됩니다. 환불 0으로 지정해야 하며, README의 확인용 조회문이 이 환불 기록을 보여 줍니다. 잘못 지정한 값을 고치는 수단은 이 단위가 만들지 않습니다.

## 진행 조건

- 브랜치 `feature-11/u7-settlement-backfill`, 기준 `origin/feature-try-ai-dlc` f36997f(병합함). PR 전에 다시 병합합니다.
- 격리 값: `VERIFY_DB_NAME=yeogi_verify_u7`, `BASELINE_PORT_OFFSET=10`, `VERIFY_REDIS_DB=1`, `BASELINE_REDIS_DB=1`. 실제 개발·운영 DB에는 실행하지 않습니다.
- 바꾸지 않는 것: 스키마(Flyway V8·Alembic 0005 없음), yeogi-common, yeogi-customer, 사람의 파일, DB 계정·권한, `.github/workflows`, 다른 단위의 설계 문서

## 단계

### Step 1: 구성 골격
- [x] `SettlementBackfillProperties`(record, 기본값과 검증): `enabled`, `operationStartedAt`(Instant, 형식이 틀리면 기동 실패), `pageSize`
- 추적: BR1.1, NFR7.77

### Step 2: 시험 실행기 확인
- [x] `./gradlew :yeogi-batch:test`(격리 스키마)와 정산 서비스 pytest가 도는지 확인합니다. `unit-test-instructions.md`의 명령을 실행해 봅니다.

### Step 3: 데이터 모델 - 구현
- 해당 없음. 스키마와 표·열을 바꾸지 않습니다.

### Step 4: 데이터 모델 - 시험
- [x] `verify.sh`의 스키마 비교와 이력이 그대로 통과하는지 봅니다(Step 13).
- 추적: NFR5.8

### Step 5: 데이터 접근 - 구현
- [x] `BackfillTargetQuery`: 예약 ID 키셋(JPQL, 잠금·사건 조건 없음)
- [x] U9 `source.py`의 `source_backfill_targets`에 `{s}` 스키마의 결제 완료 사건 없음 조건
- 추적: BR1.2, BR6.1

### Step 6: 데이터 접근 - 시험
- [x] `test_reconciliation.py`: 결제 완료 사건이 있는 결제는 원천 수에서 빠짐, 다른 사건(환불·상태 변경)만 있으면 남음
- [x] 키셋·경계는 Step 8의 흐름 시험에서 확인합니다.
- 추적: NFR7.87, NFR3.29

### Step 7: 업무 규칙 - 구현
- [x] `BackfillRestorer`(순수 판정)와 `SettlementBackfilledPayload`
  - 귀속 3가지, 사유 4가지(겹치면 모두, 결제 COMPLETED는 항상 CANCEL_UNCERTAIN), T 전 환불 합(64비트), 비우는 값(BR4.2)
- [x] `ReservationBackfill.backfillOne`: REQUIRES_NEW·READ COMMITTED, 잠금 대기 3초, JPQL 잠금(예약만), 재확인, 환불은 JPQL·사건 유무는 `SettlementEventReader`, 사건 기록은 마지막 쓰기
- [x] `SettlementBackfillTasklet`: 전제(MISSING_START, START_IN_FUTURE)는 예외로 FAILED, 건별 예외 격리, 요약(확정·확인 필요 각각 귀속 출처별)
- [x] U9 `handlers.py`: origin이 EVENT가 아닐 때만 T 전 환불 검사
- 추적: BR1.1~BR1.4, BR2, BR3, BR4, BR5.1, BR6.2

### Step 8: 업무 규칙 - 시험
- [x] `BackfillRestorerTest`: functional-spec 4절 전부, COMPLETED의 모든 조합에서 CONFIRMED 0건, 사유 겹침, 귀속 출처, 환불 합 64비트와 int 상한, 본문 필드 목록, 비우는 값
- [x] `SettlementBackfillFlowTest`: 대상 조건·T 경계·월 첫날·KST JVM, V7 이전 결제 제외, 스냅샷 우선·복원, 결제 완료 사건 있음, 페이지 경계, 로그 금지 항목, 행 불변
- [x] `SettlementBackfillConcurrencyTest`: 두 실행, 취소 두 순서(먼저 취소: CONFIRMED, 먼저 반영: NEEDS_REVIEW), 잠긴 예약 하나(그 건만 실패), 다른 연결이 결제 행을 NOWAIT로 잠글 수 있음
- [x] `SettlementBackfillFailureTest`: 기록 실패 → 그 건만 롤백·작업 FAILED → 재실행, 잠금 실패 때 순번 불변, 기록 뒤 롤백의 순번 빈틈
- [x] `SettlementBackfillPerformanceTest`: 1,000건 시간 출력, 600초 실패
- [x] `test_handlers.py`: 기존 EVENT 시험을 BACKFILL로 바꾸고 EVENT 반영·ADMIN 충돌·누적 초과를 더함
- 추적: NFR7.78, NFR7.79, NFR7.81~NFR7.86, NFR3.26~NFR3.29, NFR8.23, NFR8.24

### Step 9: 진입점 - 구현
- [x] `SettlementBackfillJobConfig`: 작업·단계, `afterStep`에서 `processSkipCount > 0`이면 `setStatus(FAILED)`와 실패 ID 설명
- [x] `SettlementBackfillRunner`: `enabled=true`일 때만 빈, `ApplicationReadyEvent`에서 한 번, 결과가 COMPLETED가 아니면 ERROR, 앱은 종료하지 않음
- 추적: BR1.1, BR5.2, NFR7.92

### Step 10: 진입점 - 시험
- [x] `SettlementBackfillJobTest`: 전제 거부 2가지(사건 0건), 기본 꺼짐, 켜면 기동 뒤 한 번 실행되고 실패해도 앱이 계속 돎, 재실행 시 중복 없음, 실행 기록(수·상태·EXIT_MESSAGE), 시작·요약 로그와 합계 식
- 추적: NFR7.77, NFR7.80, NFR7.90~NFR7.92, NFR3.28

### Step 11: 프런트엔드
- 해당 없음.

### Step 12: 운영 절차와 끝단 간
- [x] `yeogi-batch/README.md`: 실행 전(T, 수수료율, 인스턴스 하나), 실행(T에서 10분 이상 뒤), 실행 직후 확인(담당과 순서), 관리자 지정 표(정산 제외 포함)와 확인용 조회문, T 전 환불 충돌 대조 조회문, 빈틈 확인, 끄기
- [x] `SettlementBackfillRunbookTest`: README의 조회문을 읽어 실행
- [x] `SettlementBackfillE2eProducerTest`: `SETTLEMENT_BACKFILL_E2E_STARTED_AT`·`SETTLEMENT_E2E_DIR`이 있을 때만. 이전 데이터를 넣고 작업을 실행 → 한 예약을 U5와 같은 행·사건으로 취소 → 작업을 다시 실행해 사건 수가 같음 → `backfill.json`
- [x] `settlement-service/tests/backfill_e2e/`(`conftest.py`의 건너뜀 보호 포함) 4건
  - 수집 뒤: 지정 전 COMPLETED 건의 원천 거래·정산 항목 0건, CANCELED 건의 BACKFILL 거래, 확인 필요 목록
  - 대사: 초기 반영 원천·정산 증가가 같고 확인 대기 수가 맞음
  - 관리자 지정(`resolve_attribution` 호출): 환불 0(원천 거래 1건), 전액 환불(지급 0원), T 이후 취소(환불 보류 → 환불 0 지정 뒤 반영), 확인 대기 감소
  - 재수집 불변
- [x] `run-e2e.sh`: infrastructure-design cicd-pipeline 2절대로. Python에는 `SETTLEMENT_INGESTION_ENABLED=false`도 줍니다. 생산자 결과 XML은 `yeogi-batch/build/test-results/test/TEST-com.onerty.yeogi.batch.backfill.SettlementBackfillE2eProducerTest.xml`입니다.
- [x] `pyproject.toml`: `tests/backfill_e2e/**`에 S101·S608 예외
- 추적: NFR7.87~NFR7.89, NFR7.93

### Step 13: 문서와 추적
- [x] `code-summary.md`, `source-manifest.json`, `traceability.json`: 요구사항별 시험과 결과, NFR7.90~NFR7.92 포함
- [x] 최신 통합 브랜치 병합 → `./scripts/verify.sh` 종료 코드 0 → 기준선 키트와 `compare.sh` 회귀 0건
- [x] `construction/github-tracking.md` U7 행 갱신, PR 본문에 계약·U9 규칙 반영 요청 목록
- 추적: NFR8.25

## 설계와 다른 점

- 없습니다.

## Testing Contract

```json
{
  "version": 1,
  "methodology": "test-after",
  "source": "org",
  "ordering": "implement each applicable testable layer, then write and run that layer's tests.",
  "scope": "feature",
  "test_strategy": "standard",
  "project_type": "brownfield",
  "applicable_notes": [
    {
      "layer": "org",
      "text": "We treat tests as a first-class deliverable in every Bolt. The specific\nmethodology (TDD, BDD, ATDD, or classic test-after) is affirmed at\npractices-discovery and recorded in `team.md` under this heading with explicit\n`Methodology` and `Ordering` fields; Code Generation resolves those fields\nindependently from coverage, tooling, and scope notes.\n\nWhen no posture has been affirmed, our default per scope is:\n- **Methodology**: test-after\n- **Ordering**: implement each applicable testable layer, then write and run\n  that layer's tests.\n- `mvp`, `enterprise`, `feature`, `infra` add an 80% line-coverage\n  floor and CI execution before merge.\n- `bugfix`, `security-patch` add a targeted regression for the specific\n  bug/vulnerability and require the existing suite to remain green.\n- `express` uses the Minimal strategy: requirement-driven unit tests (one per\n  requirement, with a happy-path floor per component); existing tests remain\n  green.\n- `poc`, `refactor`, `workshop`, `classic` add no extra new-test floor and require the\n  existing suite to remain green.\n\nThe active `Test Strategy` still applies in every scope and determines test\nvolume/types. Scope floors are additive; they never reduce or replace the\nselected strategy.\n\nBuild and Test verifies defined coverage floors and affirmed quality targets;\nthey may not be weakened to make a step pass.\n\nAffirm a stricter posture in `team.md` if the team commits to one."
    }
  ],
  "obligations": {
    "strategy": "standard",
    "strategy_volume": [
      "Five to eight tests per component.",
      "Unit tests plus integration tests for key boundaries.",
      "Add E2E, performance, or security tests when requirements demand them."
    ],
    "scope_floor": [
      "Meet an 80% line-coverage floor.",
      "Run the selected tests in CI before merge."
    ],
    "combination_rule": "Apply every selected-strategy obligation and every scope-floor obligation; neither replaces the other, and a targeted scope regression may add the narrowest necessary test type beyond the strategy default."
  },
  "plan_profile": {
    "methodology": "test-after",
    "runner_step": "Verify the existing test runner/configuration and record the exact unit-scoped command.",
    "runner_ready_before_first_test": true,
    "testable_layers": [
      "Data model / database behavior",
      "Repository / data access",
      "Business logic",
      "API / endpoint",
      "Frontend behavior"
    ],
    "steps": [
      "Project structure and production configuration skeleton.",
      "Verify the existing test runner/configuration and record the exact unit-scoped command.",
      "Data model / database behavior - implement.",
      "Data model / database behavior - write and run its tests after implementation.",
      "Repository / data access - implement.",
      "Repository / data access - write and run its tests after implementation.",
      "Business logic - implement.",
      "Business logic - write and run its tests after implementation.",
      "API / endpoint - implement.",
      "API / endpoint - write and run its tests after implementation.",
      "Frontend behavior - implement.",
      "Frontend behavior - write and run its tests after implementation.",
      "Environment/build configuration.",
      "Documentation and traceability."
    ]
  },
  "input_sha256": "sha256:7dbde3ca77e9f7ce143c4de857d93985b0a3faecc6a8bc2dd05119b6dc8d9d3a",
  "contract_sha256": "sha256:66787a58114c62b511e9c2dbcb406550f7e2b1015922959e7cc7e93e3abdde1e"
}
```
