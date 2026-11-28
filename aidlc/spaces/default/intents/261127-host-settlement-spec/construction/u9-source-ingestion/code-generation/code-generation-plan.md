# 코드 생성 계획: U9 u9-source-ingestion

## Summary

- Builds:
  - 정산 서비스의 아웃박스 수집(빈틈 추적·확정 위치)과 원천 거래·원천 환불(결제 시각 수수료율 고정)
  - 미결제 만료 제외와 상태 이력
  - 격리·보류·재처리, 초기 반영과 귀속 확인
  - 대사와 관리자 API 6개, U10용 조회 함수
  - `verify.sh` 단계 3(끝단 간 워킹 스켈레톤)
- 진행 순서: 워킹 스켈레톤의 얇은 경로(결제 완료 → 원천 거래, 상태 이력, 빈틈, 단계 3)를 먼저 끝냅니다. 나머지는 그 위에 쌓습니다.
- Touches:
  - 새 패키지 `settlement-service/src/settlement/source_ingestion/`와 Alembic `0002_source_ingestion`
  - `startup.py`(라우터·수명 주기 작업 추가)
  - `pyproject.toml`(pytest 표시)
  - U8 마이그레이션 테스트 기대값
  - 새 `yeogi-customer` 끝단 간 생산자 시험
  - 새 `scripts/e2e/run-e2e.sh`, `scripts/verify.sh` 단계 3, 정산 서비스 README(환경 변수)
- Tests:
  - pytest 단위 약 35개: 사건 검증, 설정, 문장 검사, 위치 계산, KST 변환, 대사 계산
  - DB 통합 약 45개: 수집·빈틈·멱등·격리·보류·환불·만료·초기 반영·귀속·관리자 API·대사·잠금·성능
  - 끝단 간: pytest 5개 이상, Java 생산자 1개

## 근거

> 근거 문서:
> - `construction/u9-source-ingestion/functional-design/`(entities.md, rules.md, functional-spec.md)
> - `nfr-requirements/`(전체), `nfr-design/`(전체)
> - `infrastructure-design/`(cicd-pipeline.md 2절·2.1절, infrastructure-specification.md)
> - `inception/contract-design/contract-summary.md`(1.1~1.4절, C2, C7, C9)
> - `inception/requirements-analysis/requirements.md`(FR13.1, FR14.4, FR22.1, FR23.3, NFR7)
> - `inception/delivery-planning/bolt-plan.md`(워킹 스켈레톤, B2)
>
> 사용자 스토리 단계는 실행하지 않았으므로 각 단계는 요구사항(FR, NFR7.x 등)과 업무 규칙(BR)으로 추적합니다.

## 진행 조건

- 브랜치는 `feature-6/u9-source-ingestion`이고, 설계 커밋은 `d5857d9`입니다. 빌드 전에 최신 `origin/feature-try-ai-dlc`(`199c842`, #58·#63·#64 포함)를 병합합니다(Step 0). PR 전에 한 번 더 병합합니다.
- 검증 격리 값은 `VERIFY_DB_NAME=yeogi_verify_u9`, `BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`, `SPRING_DATA_REDIS_DATABASE=1`입니다. 끝단 간 단계는 `yeogi_verify_u9_e2e`, `yeogi_verify_u9_e2e_stl`만 씁니다. 개발 스키마 `yeogi-v2`는 건드리지 않습니다.
- 기존 Spring 서비스의 제품 코드는 바꾸지 않습니다(시험 코드만 추가). U8 모듈 코드도 바꾸지 않고, 앱 조립(`startup.py`)에 연결만 더합니다.
- DB 계정·권한을 만들거나 바꾸지 않습니다. 사람의 파일(`.env.sample`, `.gitignore`, 루트 `README.md`)도 바꾸지 않습니다.
- 사람 결정은 두 가지입니다(2026-11-29).
  - 결제 시각에 유효한 수수료율이 없으면 관리자가 기존 버전을 지정합니다(메시지 179f1a85).
  - 워킹 스켈레톤은 U9 단위 확인 때 사람이 승인합니다.

## 단계

### Step 0: 최신 통합 브랜치 병합
- [ ] `git merge origin/feature-try-ai-dlc`. #63으로 예약 API가 고객 토큰을 요구합니다. 끝단 간 생산자는 공통 발급기로 고객 토큰을 만들어 호출합니다(U3 `CustomerTokenFlowTest`와 같은 방식).

### Step 1: 패키지 골격과 설정
- [ ] `source_ingestion/` 모듈 파일을 만듭니다(logical-components 1절).
- [ ] `settings.py`: 환경 변수 6개와 범위 검증(infrastructure-specification 환경 변수 표). 스키마 이름은 정규식으로 검증하고, 틀리면 `ConfigError`입니다. 근거: NFR6.23
- [ ] `pyproject.toml`: pytest 표시 `e2e`를 등록하고 `addopts`에 `-m "not e2e"`를 넣습니다. 근거: cicd-pipeline 2.1절
- 추적: NFR6.23, NFR7.29

### Step 2: 테스트 실행기 확인과 단위 범위 명령 기록
- [ ] 기존 `uv run pytest`(U8 구성, `db` 표시, 커버리지 80%)가 새 패키지를 잡는지 확인합니다.
- [ ] `unit-test-instructions.md`의 1번(DB 없음), 2번(DB 포함), 3번(끝단 간) 명령을 실행해 확인합니다.
- 추적: 구현 단계 Testing Standards

### Step 3: 데이터 모델 - 구현
- [ ] Alembic `0002_source_ingestion`(entities.md 물리 타입)
  - 표 10개: `ingestion_state`, `outbox_gap`, `processed_event`, `source_transaction`, `source_refund`, `unpaid_expiry`, `reservation_status_history`, `quarantined_event`, `attribution_review`, `backfill_marker`
  - 유일·외래 키·검사 제약
  - `quarantined_event`: OPEN일 때만 eventId 유일. 생성 열 + 유일 인덱스로 둡니다.
  - 인덱스
  - `settlement_lock` 행 `source_ingestion`, `ingestion_state` 행(id=1, 위치 0)
- [ ] `models.py`: ORM 모델(U8 `Base`·`UtcDateTime`)
- 추적: entities.md, NFR5.1

### Step 4: 데이터 모델 - 테스트 작성·실행
- [ ] `tests/test_migrations.py`·`tests/db/test_schema.py` 기대값에 0002를 넣습니다. 새 표·제약·인덱스·초기 행을 확인합니다. 근거: NFR5.1
- [ ] DB 시험: 유일 제약(같은 eventId, paymentId, refundId), 검사 제약(누적 환불 ≤ 금액, 음수 금액), OPEN 격리 사건 중복 거부
- [ ] 실행: 단위 명령 2번(정산 스키마 테스트만)
- 추적: BR2.1, BR4.3, BR5.1, NFR3.9

### Step 5: 기존 스키마 읽기와 사건 검증 - 구현
- [ ] `source.py`: 문장 레지스트리(아웃박스 범위 읽기, 순번 목록 조회 500개씩, 대사 원천 건수 3종). 잠금 없는 SELECT이고, 스키마 이름은 백틱으로 감쌉니다. 근거: NFR6.22, NFR6.23
- [ ] 엔진 `before_cursor_execute` 훅: 기존 스키마 대상의 SELECT가 아닌 문장·잠금 구문을 거부합니다. 근거: security-design 3절
- [ ] `events.py`: 유형 5개의 pydantic 엄격 모델(열 범위·길이·열거, `extra="ignore"`)과 검증 결과(사유 코드, 필드 이름, 오류 종류. 입력값은 버림). 근거: BR2.2, BR2.3, BR3.1, NFR6.24
- 추적: BR3.1, NFR6.22~NFR6.24

### Step 6: 기존 스키마 읽기와 사건 검증 - 테스트 작성·실행
- [ ] 단위 시험
  - 유형별 정상·필수 누락·범위 초과(2^31, 2^63)·열거 오류·시간대 없는 시각·알 수 없는 필드 무시·schemaVersion 2
  - detail에 입력값 없음
  - 레지스트리 문장 검사(SELECT, 잠금 구문 없음)
  - 훅이 UPDATE·`FOR UPDATE`를 거부
  - 스키마 이름 주입 입력(`a;DROP`, `` a`b ``, 공백, 빈 값, 65자)
- [ ] 실행: 단위 명령 1번
- 추적: BR2.3, BR3.1, NFR6.22~NFR6.24

### Step 7: 얇은 경로 - 수집과 결제 완료·상태 이력 구현 (워킹 스켈레톤)
- [ ] `handlers.py`
  - `PaymentCompleted`: 원천 거래를 만들고, 수수료율은 U8 `effective_rate_at(paidAt)`으로 고정합니다. 없으면 CONFLICT(NO_COMMISSION_RATE)입니다. 중복이면 DUPLICATE, 값이 다르면 CONFLICT입니다. 근거: BR4.1~BR4.3, FR13.1, FR22.1
  - `ReservationStatusChanged`: 이력을 저장합니다. 근거: BR6.2
  - 처음 보는 유형은 IGNORED입니다. 근거: BR2.2
- [ ] `ingest.py`: 실행 한 번(reliability-design 1·2절 순서)
  - 잠금 대기 5초 설정과 복원(실패하면 연결 무효화), 이름 잠금, 잠금 경합이면 건너뜀
  - 미해결 빈틈 재조회, `scannedPosition`부터 읽기
  - 사건별 저장점과 오류 분류(사건 격리 목록, 실행 롤백 목록, 차단 규칙 5건, 격리 삽입 실패 시 롤백)
  - 새 빈틈 기록, 만료(DB 시각), 확정 위치 갱신
  - 결과 로그(observability-design 1절)
  - 근거: BR1.1~BR1.5, BR2.1, BR3.5, NFR7.29~NFR7.33, NFR7.36, NFR7.37
- [ ] `__main__.py`: 한 번 실행하는 명령줄
- 추적: FR13.1, FR22.1, NFR7.31

### Step 8: 얇은 경로 - 테스트와 끝단 간 단계 (워킹 스켈레톤 완료)
- [ ] DB 통합 시험(아웃박스 행을 시험이 기존 스키마 쪽 격리 스키마에 직접 넣음)
  - 결제 완료 → 원천 거래(값, 수수료율 버전, basis points), 같은 사건 재실행 시 변화 없음
  - 같은 결제 다른 사건(값 같음 DUPLICATE, 다름 CONFLICT)
  - 수수료율 없음 CONFLICT
  - 빈틈 PENDING → 도착 RESOLVED, 대기 초과 EXPIRED → 늦은 도착 RESOLVED
  - 확정 위치는 PENDING에서 멈추고 scannedPosition은 계속 진행(600건 두 번)
  - 잠금을 기다린 실행이 앞 실행 결과를 봄
  - 두 스레드 동시 수집 시 중복 0
  - 사건 오류 분류: DataError 격리, ProgrammingError 실행 롤백, 차단 규칙
  - 실행 중 DB 오류 주입 시 롤백 뒤 다음 실행 결과 동일
  - 로그 형식과 본문 값 없음
  - 500건 10초 단정(NFR7.25)
- [ ] 끝단 간: `yeogi-customer` `SettlementE2eProducerTest`
  - `@EnabledIfEnvironmentVariable("SETTLEMENT_E2E_DIR")`
  - 고객 토큰으로 예약 API 호출, U2 기록 기능으로 `PaymentCompleted`
  - 롤백 순번, 늦은 커밋 쌍(`CountDownLatch`로 X 먼저), 순번은 SELECT로 읽음
  - 신호 파일과 생존 확인
- [ ] `tests/e2e/test_skeleton.py`(`e2e` 표시, 5개 이상): cicd-pipeline 2절 5단계 순서, 시간 단정, 측정값 출력
- [ ] `scripts/e2e/run-e2e.sh`(cicd-pipeline 2절·2.1절)와 `scripts/verify.sh` `stage_e2e`
  - 이름 검사, `setsid`, 그룹 종료, `lock_wait_timeout` 10초 삭제
  - JUnit XML 두 개 확인, 기다림 한도
- [ ] 실행: 단위 명령 3번(단계 3만), 결과를 code-summary에 기록 — 워킹 스켈레톤 얇은 경로 완료
- 추적: NFR7.25, NFR7.27, NFR7.29~NFR7.33, NFR7.35, NFR3.9, BR1, BR4

### Step 9: 나머지 사건 처리 - 구현
- [ ] `handlers.py`
  - `PaymentRefunded`: refundId 멱등, 결제 없으면 HELD, 결제 없을 것이 확정이면 CONFLICT(REFUND_WITHOUT_PAYMENT), 예약 불일치, 운영 시작 전, 초과 환불. 근거: BR5.1~BR5.4, FR22.1
  - `ReservationExpired`: 만료 기록, 원천 거래가 있으면 CONFLICT. 근거: BR6.1, FR14.4
  - `SettlementBackfilled`: CONFIRMED(결제 있음 → 원천 거래 BACKFILL, 없음 → 기록만, 일부만 → MALFORMED), NEEDS_REVIEW → 귀속 확인, backfill_marker 지문으로 중복·충돌 판단. 근거: BR7.1~BR7.3, FR23.3
- [ ] 보류
  - 같은 예약에 OPEN 형식 오류·충돌이 있으면 HELD(상태 이력은 제외)
  - 실행 끝에 OPEN HELD 재시도. 다른 결과가 되면 HELD 행을 닫고 새 행을 만듭니다.
  - 근거: BR3.2, BR3.4
- 추적: FR14.4, FR22.1, FR23.3, NFR7.32

### Step 10: 나머지 사건 처리 - 테스트 작성·실행
- [ ] DB 통합 시험
  - 환불 정상·중복·값 다름·결제 전 환불 HELD → 결제 도착 뒤 자동 반영
  - 결제 없는 초기 반영 뒤 환불 CONFLICT, 운영 시작 시각 경계(직전·직후)
  - 누적 = 결제 금액(허용), 초과(충돌), 2^31−1 경계
  - 만료 정상·중복·결제된 예약 만료 CONFLICT
  - 초기 반영 CONFIRMED·결제 없음·일부 값·NEEDS_REVIEW·같은 예약 재전송(같음·다름)
  - 형식 오류 뒤 같은 예약 결제·환불 HELD, 상태 이력은 HELD 아님
  - HELD가 충돌이 되는 경우 행 두 개
- [ ] 실행: 단위 명령 2번
- 추적: BR3.2, BR3.4, BR5, BR6, BR7, NFR2.1

### Step 11: 관리자 처리·대사·조회 - 구현
- [ ] `admin.py`
  - 격리 처리: RETRY(아웃박스 재조회, NO_COMMISSION_RATE는 버전 지정), EXCLUDE
  - 귀속 지정: ATTRIBUTE 필수 값, 수수료율 지정, EXCLUDE
  - 빈틈 롤백 확인
  - 모두 수집 잠금 5초(초과 409 INGESTION_BUSY), 수행자·DB 시각·사유 기록, 처리 뒤 그 예약 HELD 재시도
  - 근거: BR1.6, BR3.3, BR4.2, BR8.1, NFR6.21, NFR6.25
- [ ] `reconciliation.py`
  - 네 범주. 원천 쪽 질의는 결제 COMPLETED·CANCELED(paid_at 있음), 환불, UNPAID_EXPIRED이고, 운영 시작 시각 이후만 셉니다.
  - KST 날짜는 양쪽 모두 `DATE(시각 + INTERVAL 9 HOUR)`이고, 기간 매개변수는 zoneinfo로 바꿉니다. 불일치 목록도 만듭니다.
  - 근거: BR9.1, BR9.2, NFR7.34, NFR7.38
- [ ] `queries.py`: `find_source_transactions`(KST 월, 누적 환불 포함), `find_refunds_since`, `reconciliation_status`. 근거: BR10.1, FR22.1
- [ ] `api.py`: 관리자 API 6개(`require_admin`, 요청 본문 pydantic, 사유 1~500자). 목록 응답에는 payload를 넣지 않습니다. 근거: C7, NFR6.20, NFR6.24
- [ ] `scheduler.py`와 `startup.py`
  - 수명 주기 주기 작업(설정으로 켬), 실행 중이면 틱 건너뜀
  - 종료 신호는 사건마다 확인, 30초 뒤 엔진 정리
  - 라우터 연결
  - 근거: NFR7.29
- 추적: FR23.3, FR22.1, FR14.4, NFR7.34, NFR7.38

### Step 12: 관리자 처리·대사·조회 - 테스트 작성·실행
- [ ] API 시험
  - 여섯 경로 모두 토큰 없음 401, HOST·CUSTOMER 403(라우터 순회)
  - 사유 없음 400, 두 번째 처리 409, 잠금 중 409
  - 격리 RETRY 성공·실패(409), NO_COMMISSION_RATE에 버전 지정(없는 버전 400) → rateAssignedBy 기록
  - EXCLUDE 뒤 HELD 재처리
  - 귀속 ATTRIBUTE(필수 값 누락 400, paymentId 중복 409, 수수료율 지정) → 원천 거래 origin ADMIN·createdBy, EXCLUDE
  - 목록 필터, 빈틈 롤백 확인(EXPIRED만, PENDING 409)
- [ ] 대사 시험
  - 범주별 건수, 환불된 결제가 불일치가 아님, 만료 뒤 갱신된 예약
  - KST 23:59:59와 00:00 사건이 다른 날짜, 미처리 항목 포함
  - 운영 시작 시각 유무
  - 1만 건 5초(NFR7.28)
- [ ] 조회 함수 시험: KST 월 경계, 누적 환불, 위치 이후 환불
- [ ] 주기 작업 시험: 꺼짐이면 실행 안 함, 겹침 건너뜀, 종료 대기
- [ ] 삭제 경로 없음(패키지 소스에 DELETE 없음), 기존 스키마 행 그대로
- [ ] 실행: 단위 명령 2번
- 추적: NFR6.20~NFR6.25, NFR7.28, NFR7.34, NFR7.38, NFR5.1, FR23.3

### Step 13: 프런트엔드
- 해당 없음(화면 없음).

### Step 14: 환경·빌드 구성
- [ ] 정산 서비스 README에 환경 변수 6개와 수집 실행 방법을 적습니다(루트 README는 사람의 파일이라 바꾸지 않음).
- [ ] `.github/workflows/main.yml`은 바꾸지 않습니다.
- 추적: infrastructure-specification

### Step 15: 문서와 추적
- [ ] `code-summary.md`, `source-manifest.json`, `traceability.json`을 작성합니다. 다음을 기록합니다.
  - 요구사항별 시험 명령과 결과
  - 빈틈 대기·주기 측정값과 결정(NFR7.27)
  - 끝단 간 단계 출력
  - 실행하지 않은 시험과 이유(MySQL 8.0.41 컨테이너 유무 등)
- [ ] `./scripts/verify.sh`(격리 값, 단계 3 포함) 종료 코드 0과 기준선 키트 회귀 0건을 기록합니다.
- [ ] `construction/github-tracking.md` U9 행을 갱신합니다.
- 추적: NFR7.27, NFR7.35, NFR8.9

## 설계와 다른 점

- 없음. 단계 순서는 워킹 스켈레톤 얇은 경로를 먼저 끝내도록 두 번에 나눴습니다. 각 층은 Testing Contract의 test-after 순서(구현 → 그 층의 시험)를 따릅니다.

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
