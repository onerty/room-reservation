# 코드 생성 계획: U11 u11-settlement-dispute

## Summary

- Builds:
  - 호스트의 정산 이의 제기(`POST /host/statements/{id}/disputes`). 자기에게 귀속된, 확정 후 처리 전 정산서만 받고, 정산서당 열린 이의는 하나입니다.
  - 관리자의 이의 목록(`GET /admin/disputes`)과 승인·반려(`POST /admin/disputes/{id}/decision`)
  - 승인 시 U10 `add_adjustment`로 같은 트랜잭션에서 DISPUTE 조정을 추가합니다. 처리 완료(지급·회수 완료)면 409입니다.
  - 이의와 상태 이력 표(Alembic 0004), 이의 정합성 점검(시험 전용)
- Touches:
  - settlement-service `src/settlement/dispute/`(신규: models, service, consistency, api)
  - `startup.py`(라우터)
  - `migrations/versions/0004_settlement_dispute.py`, `migrations/env.py`
  - 시험 지원: `tests/test_migrations.py`, `tests/db/test_schema.py`, `tests/db/conftest.py`(정리 순서)
  - `settlement-service/README.md`(API 절)
- Tests:
  - `tests/db/statement/dispute/` 시험 파일 7개(흐름, 권한, 입력, 경합, 실패 주입, 정합성, 성능)
  - 단위 시험 1개(삭제 경로 없음)
  - 기존 U10 시험 전부 통과(회귀)

## 근거

> 근거 문서:
> - `construction/u11-settlement-dispute/functional-design/`(entities.md, rules.md, functional-spec.md, reviews)
> - `nfr-requirements/`(전체), `nfr-design/`(전체), `infrastructure-design/`(전체)
> - `inception/contract-design/contract-summary.md`(C7, C8, C9)
> - `inception/requirements-analysis/requirements.md`(FR21, NFR1~NFR8)
> - `inception/delivery-planning/bolt-plan.md`(B8)
>
> 사용자 스토리 단계는 실행하지 않았으므로 각 단계는 요구사항(FR, NFR)과 업무 규칙(BR)으로 추적합니다.

## 진행 조건

- 브랜치는 `feature-10/u11-settlement-dispute`이고, 기준은 `origin/feature-try-ai-dlc` 4fcbe87입니다. 구현 전(Step 0)과 PR 전에 최신을 병합합니다.
- 격리 값은 다음과 같습니다. 개발 스키마는 건드리지 않습니다.
  - `VERIFY_DB_NAME=yeogi_verify_u11`, `BASELINE_PORT_OFFSET=10`, `VERIFY_REDIS_DB=1`, `BASELINE_REDIS_DB=1`
- 사람에게 질문한 것은 없습니다. 정책은 FR21과 계약에서 나오고, 나머지는 근거를 남긴 기본값입니다.
- 바꾸지 않는 것
  - U10 코드(`statement/` 패키지)와 U10 자동 점검·반영 작업
  - 기존 서비스(Spring)와 Flyway
  - 사람의 파일(루트 README, `.env.sample` 등)
- 계약 C7·C8에 더하는 항목(409 사유, 목록 필터)은 PR 본문에 적고 Main에 반영을 요청합니다.

## 단계

### Step 0: 최신 통합 브랜치 병합
- [ ] `git fetch origin` 뒤 `git merge origin/feature-try-ai-dlc`를 실행합니다.

### Step 1: 특성 시험
- 해당 없음. 기존 흐름을 바꾸지 않습니다(cicd-pipeline 2절). 회귀는 기존 U10 시험과 기준선 키트로 확인합니다(NFR8.22).

### Step 2: 테스트 실행기 확인과 단위 범위 명령 기록
- [ ] `scripts/verify-settlement.sh`가 `tests/db/statement/dispute/`를 수집하는지 확인합니다. `unit-test-instructions.md`의 명령을 실행해 봅니다.
- 추적: 구현 단계 Testing Standards

### Step 3: 데이터 모델 - 구현
- [ ] `dispute/models.py`: `SettlementDispute`, `DisputeStatusHistory`
  - 상태 CHECK, 상태별 결정 필드 조합 CHECK
  - 인덱스 `(statement_id, status)`, `(status, submitted_at)`
  - 외래 키: 정산서·조정·이의
- [ ] `migrations/versions/0004_settlement_dispute.py`
  - `revision = "0004"`, `down_revision = "0003"`
  - 만들기만 합니다. `ON DELETE` 원시 SQL은 쓰지 않고, downgrade는 역순 삭제입니다.
- [ ] `migrations/env.py`: 모델을 가져옵니다.
- 추적: entities.md, NFR5.7

### Step 4: 데이터 모델 - 테스트 작성·실행
- [ ] `tests/test_migrations.py`: 기대 목록에 0004를 넣습니다. 파괴적 문장 검사는 그대로 적용됩니다.
- [ ] `tests/db/test_schema.py`: 마이그레이션 스키마와 모델 비교에 U11 표를 포함합니다.
- [ ] `tests/db/conftest.py`: `_U10_TABLES` 맨 앞에 `dispute_status_history`, `settlement_dispute`를 넣습니다.
- [ ] 정합성 시험의 일부로 CHECK 제약 위반 INSERT가 거부되는지 확인합니다.
- [ ] 실행: 단위 명령(마이그레이션·스키마 시험)
- 추적: NFR5.7, NFR8.22

### Step 5: 데이터 접근 - 구현
- [ ] `dispute/service.py`의 조회·잠금 함수
  - 이의 행 잠금 조회(`with_for_update`, `populate_existing`)
  - 정산서의 열린 이의 조회
  - 목록 질의: 필터, 접수순, `limit ≤ 200`, `offset`, 정산서 정보 조인
- [ ] `dispute/consistency.py`: `check_disputes(session) -> list[str]`(NFR4.4 (1)~(4))
- 추적: BR4.1, NFR4.4

### Step 6: 데이터 접근 - 테스트 작성·실행
- [ ] `tests/db/statement/dispute/__init__.py`, `conftest.py`
  - 자동 `check_disputes`를 겁니다. `allow_inconsistency` 표시가 있으면 건너뜁니다.
  - 이의 만들기 픽스처를 둡니다.
- [ ] `test_dispute_consistency.py`
  - 정상 시나리오에서 점검 결과가 비어 있는지 확인합니다.
  - 위반 네 종류를 직접 만들어 점검이 잡는지 확인합니다: 승인 이의에 조정 없음 또는 금액 다름, 반려 이의를 가리키는 DISPUTE 조정, 열린 이의 둘, 필드 조합 위반. 이 시험은 `allow_inconsistency` 표시를 붙입니다.
- [ ] 실행: 단위 명령
- 추적: NFR4.4, BR3.2

### Step 7: 업무 규칙 - 구현
- [ ] `service.submit(session, statement_id, host_id, content)`
  - U10 `lock_statement`로 정산서를 잠급니다.
  - 404 `NOT_FOUND`: 없음·남의 것·초안
  - 409 `DISPUTE_NOT_ALLOWED`: PAID·RECOVERED
  - 409 `DISPUTE_ALREADY_OPEN`
  - 이의와 이력(HOST)을 INSERT합니다.
- [ ] `service.decide(session, dispute_id, decision, reason, amount, actor)`
  - 이의를 잠급니다.
  - 404 `NOT_FOUND`, 409 `DISPUTE_ALREADY_DECIDED`
  - 승인: U10 `add_adjustment(DISPUTE, str(id), …)`를 부릅니다. `StatementAlreadyProcessed`는 409 `STATEMENT_ALREADY_PROCESSED`로 바꾸고, 다른 `StatementError`는 그대로 돌려줍니다.
  - 반려: 결정 필드만 바꿉니다.
  - 이력(ADMIN)을 남기고 flush합니다.
- [ ] 오류는 U10 `StatementError` 형식(상태·코드·메시지)입니다. 시각은 `db_utc_now`입니다.
- 추적: FR21.1~FR21.4, BR1, BR2, BR3.1

### Step 8: 업무 규칙 - 테스트 작성·실행
- [ ] `test_dispute_flow.py`
  - 제기 201과 이력
  - 승인 양수(합계 증가)
  - 승인 음수(지급 대기 → 회수 대기, 합계 음수)
  - 정산 항목 불변, 조정 원인 키 (DISPUTE, id)
  - 반려(정산서 불변)
  - 처리 완료 정산서에 제기 409, 열린 이의 409, 결정 뒤 재제기 201
  - 결정된 이의 409
  - 처리 완료 뒤 승인 409(이의 SUBMITTED 유지)·반려 200
  - 이력 수행자·시각
  - 로그 형식·금지 항목, 커밋 뒤 성공 로그
- [ ] `test_dispute_concurrency.py`
  - 결정 둘(승인·승인, 승인·반려)
  - 지급 먼저 → 승인 409
  - 승인 먼저 → 옛 version 지급 409
  - 제기 둘(201 1건, 409 1건, 500·교착 없음)
- [ ] `test_dispute_failure.py`: 이력 저장을 실패시키고 조정·정산서 합계·version·이의가 모두 그대로인지 확인합니다.
- [ ] 실행: 단위 명령
- 추적: NFR3.23~NFR3.25, NFR7.72~NFR7.75, NFR6.34, NFR6.35

### Step 9: API - 구현
- [ ] `dispute/api.py`
  - `host_router`(`require_host`)와 `admin_router`(`require_admin`)
  - 엄격 본문 모델: `extra="forbid"`, `StrictInt`, 길이, decision과 금액 조합 검증기, null 금액 처리. `str_strip_whitespace`는 쓰지 않습니다.
  - 세션은 `app.state.statement_session_factory` + `session.begin()`입니다.
  - 성공 로그는 블록을 나온 뒤에 남깁니다.
- [ ] `startup.py`에서 `include_router` 두 줄을 더합니다.
- 추적: C7, C8, NFR6.31~NFR6.33

### Step 10: API - 테스트 작성·실행
- [ ] `test_dispute_api.py`
  - 세 경로 × 역할: 토큰 없음 401, 잘못된 역할 403
  - 다른 호스트·초안·없는 정산서 404, 없는 이의 404
  - 입력 경계
    - 금액 0·±2^31−1·±2^31·소수·문자열·불리언·null
    - REJECT에 금액, 모르는 필드
    - 내용 2,000·2,001자, 사유 500·501자, 공백만
  - 응답 형식(201·200 본문, 시각 `Z`)
  - 목록 필터·쪽
- [ ] `test_dispute_source.py`(DB 없음): `dispute` 패키지에 DELETE·TRUNCATE가 없고 라우터에 DELETE 경로가 없는지 확인합니다.
- [ ] 실행: 단위 명령
- 추적: NFR6.31~NFR6.33, NFR5.7

### Step 11: 성능 시험
- [ ] `test_dispute_performance.py`(`perf`)
  - 항목 1,000건 정산서의 승인 한 건, 제기 한 건
  - 이의 1,000건 중 `limit=200` 목록
  - `[perf]` 줄로 출력하고, 실패 조건은 10초입니다.
- 추적: NFR1.8

### Step 12: 프런트엔드
- 해당 없음(화면 없음).

### Step 13: 환경·빌드 구성
- [ ] 새 환경 변수·의존성은 없습니다.
- [ ] `settlement-service/README.md` API 절에 U11 경로 세 개와 오류 코드를 더합니다.
- 추적: infrastructure-specification 2·3절

### Step 14: 문서와 추적
- [ ] `code-summary.md`, `source-manifest.json`, `traceability.json`을 작성합니다. 다음을 기록합니다.
  - 요구사항별 시험과 결과
  - 성능 측정값
  - 설계와 다른 점
- [ ] 최신 통합 브랜치를 다시 병합한 뒤 다음을 기록합니다.
  - `./scripts/verify.sh`(격리 값) 종료 코드 0
  - 기준선 키트 회귀 0건
- [ ] `construction/github-tracking.md` U11 행을 갱신합니다.
- 추적: NFR8.22

## 설계와 다른 점

- 없습니다.
- 특성 시험 단계는 기존 흐름을 바꾸지 않으므로 비어 있습니다.
- 이후 각 층은 Testing Contract의 test-after 순서(구현 → 그 층의 시험)를 따릅니다.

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
