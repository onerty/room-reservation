# 코드 생성 계획: U10 u10-settlement-statement

## Summary

- Builds:
  - (숙소, 귀속 호스트, 월) 정산서의 월 초안 생성·갱신, 금액 계산, 확정, 부호 기반 상태 전이
  - 확정 후 환불 조정, 늦은 거래 조정(사람 결정 Q2), 이월 대기 조정과 조정만 있는 정산서
  - 지급·회수 완료 기록
  - 확정 전 대사 경고(Q1), 기한 초과 표시(Q3), 합산 환불 내역(Q4)
  - 관리자 API 5개와 호스트 API 2개, U11용 `add_adjustment`·`get_statement_state`
  - 정합성 점검, 주기 작업
- Touches:
  - 새 패키지 `settlement-service/src/settlement/statement/`와 Alembic `0003_settlement_statement`
  - `auth.py`(`require_host` 추가), `startup.py`(라우터·주기 작업 연결)
  - 시험 정리 목록(`tests/db/conftest.py`), U8 마이그레이션 시험 기대값, 정산 서비스 README
- Tests:
  - pytest 단위 약 30개: 계산, KST 월, 설정, 경고 분류, 소스 검사
  - DB 통합 약 60개: 생성·갱신·멱등·확정·조정·이월·상태·지급·권한·입력·이력·동시성·대사 경고·늦은 반영·실패 격리·정합성·로그·주기 작업
  - 성능 4종: 축소판은 매 검증, 전체 규모는 한 번(완료 조건)

## 근거

> 근거 문서:
> - `construction/u10-settlement-statement/functional-design/`(entities.md, rules.md, functional-spec.md, functional-design-questions.md)
> - `nfr-requirements/`(전체), `nfr-design/`(전체), `infrastructure-design/`(전체)
> - `inception/contract-design/contract-summary.md`(1.1절, 1.3절, C7·C8, C9)
> - `inception/requirements-analysis/requirements.md`(FR11, FR14~FR23, NFR1~NFR8)
> - `inception/domain-design/decisions.md`(ADR-007, ADR-011, ADR-012, ADR-014, ADR-015)
> - `inception/delivery-planning/bolt-plan.md`(B6)
>
> 사용자 스토리 단계는 실행하지 않았으므로 각 단계는 요구사항(FR, NFR)과 업무 규칙(BR)으로 추적합니다.

## 진행 조건

- 브랜치는 `feature-7/u10-settlement-statement`이고, 설계 커밋은 `1c9192e`입니다.
  - 빌드 전에 최신 `origin/feature-try-ai-dlc`를 병합합니다(Step 0). #51(PR #77, `VERIFY_REDIS_DB`) 등이 들어 있습니다.
  - PR 전에 한 번 더 병합합니다.
- 검증 격리 값: `VERIFY_DB_NAME=yeogi_verify_u10`, `BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`, `VERIFY_REDIS_DB=1`. 개발 스키마 `yeogi-v2`는 건드리지 않습니다.
- 바꾸지 않는 것
  - 기존 Spring 서비스 코드와 Flyway(V7 쓰지 않음)
  - U9 코드
  - DB 계정·권한
  - 사람의 파일(`.env.sample`, `.gitignore`, 루트 `README.md` 등)
- 사람 결정(2026-11-29, 메시지 ec4b1de3): Q1~Q4 모두 A입니다(functional-design-questions.md).
- U5·U6보다 먼저 만드므로, 원천 거래·원천 환불은 시험이 정산 스키마에 직접 넣는 시험용 데이터로 검증합니다(bolt-plan B6).

## 단계

### Step 0: 최신 통합 브랜치 병합
- [ ] `git fetch origin` 뒤 `git merge origin/feature-try-ai-dlc`. 충돌이 나면 해소하고 기록합니다.

### Step 1: 패키지 골격과 설정
- [ ] `statement/` 모듈 파일을 만듭니다(logical-components 1절).
- [ ] `settings.py`: `SETTLEMENT_STATEMENT_JOBS_ENABLED`, `SETTLEMENT_STATEMENT_JOBS_INTERVAL_SECONDS`(60~3600), `SETTLEMENT_OPERATION_STARTED_AT`(U9와 같은 해석). 엄격하게 해석하고, 틀리면 `ConfigError`입니다.
- [ ] `months.py`
  - KST 대상 월·지급 예정일(다음 달 10일)
  - 끝난 달 판단
  - KST 월의 UTC 범위
  - 운영 시작 월 하한
- 추적: BR3.1, BR3.5, BR9.1, infrastructure-specification 2

### Step 2: 테스트 실행기 확인과 단위 범위 명령 기록
- [ ] 기존 `uv run pytest`(U8·U9 구성, `db`·`perf`·`e2e` 표시, 커버리지 80%)가 새 패키지를 잡는지 확인합니다.
- [ ] `unit-test-instructions.md`의 1번(DB 없음)과 2번(DB 포함) 명령을 실행해 확인합니다.
- 추적: 구현 단계 Testing Standards

### Step 3: 데이터 모델 - 구현
- [ ] Alembic `0003_settlement_statement`(entities.md 물리 타입)
  - 표 8개, 유일·외래 키·검사 제약·인덱스
  - `settlement_lock` 행 `statement_jobs`
  - downgrade는 역순 삭제와 잠금 행 삭제
- [ ] `models.py`: ORM 모델(U8 `Base`·`UtcDateTime`)
- [ ] `migrations/env.py`, 시험 정리 목록(U10 표 → U9 표 → 수수료율 버전, 잠금 행은 남김)
- 추적: entities.md, NFR5.4, NFR3.10, NFR3.13

### Step 4: 데이터 모델 - 테스트 작성·실행
- [ ] `test_migrations.py`·`test_schema.py` 기대값에 0003을 넣습니다(모델과 스키마 비교, 파괴 문장 없음).
- [ ] DB 시험: 유일 제약 5종(정산서 키, 항목 원천 거래, 조정 원인 키, 반영 기록, 지급 기록), 검사 제약(합계 = 항목 + 조정, 열거), 잠금 행 존재
- [ ] 실행: 단위 명령 2번(스키마 시험만)
- 추적: NFR3.13, NFR5.4, BR1.1

### Step 5: 계산과 조회 기반 - 구현
- [ ] `calculation.py`: 수수료·지급액(정수 bp), 합계, 부호 → 상태. int만 씁니다. 근거: BR2, BR4.1, BR6.1, NFR2.2
- [ ] `aggregate.py`의 읽기 부분
  - 잠금 읽기(`FOR UPDATE` + `populate_existing`, READ COMMITTED 세션)
  - 원인 정산서 찾기, 다음 처리 전 정산서 찾기
  - 직전 반영 지급액(조정·이월 대기 조정의 최근 recalculated, 없으면 항목 지급액)
  - 근거: BR5.2, BR5.4, scalability-design 4절
- [ ] `views.py`: 목록·상세 본문(근거, 환불 내역 Q4, 기한 초과, 이력). 근거: BR7, BR9.1
- 추적: FR15, FR22, NFR2.2

### Step 6: 계산과 조회 기반 - 테스트 작성·실행
- [ ] 단위 시험
  - FR15 예시(수수료율 10.5%)
  - 경계값: 결제 0·1원, bp 0·9999, 2^31−1, 64비트 합계
  - 부호 → 상태
  - KST 월·지급 예정일·끝난 달
  - 설정 엄격 해석
  - `calculation.py`에 float·Decimal 없음(소스 검사)
- [ ] DB 시험: 직전 반영 지급액(항목만, 환불 조정 뒤, 이월 대기 뒤, 늦은 거래 뒤)
- [ ] 실행: 단위 명령 1번, 2번(해당 파일)
- 추적: BR2, BR5.2, NFR2.2

### Step 7: 초안 생성과 확정 - 구현
- [ ] `aggregate.py`의 쓰기 부분
  - 항목 추가·갱신(한 번 읽은 원천 환불로 계산과 반영 기록)
  - 합계 재계산, version 증가(바뀐 경우만), 이력
- [ ] `generation.py`
  - 생성 실행 기록(RUNNING → COMPLETED)
  - 묶음 선정(대상 거래 + 이월 대기)
  - 묶음별 트랜잭션, 이월 대기 조정 붙이기
  - 실패 격리, 1062 재시작
- [ ] `jobs.py`: 전용 연결 작업 잠금(5초 대기, 대기 설정 복원), 같은 프로세스 겹침 방지, 잠금 끊김 확인
- [ ] `warnings.py`: 관련·전역 경고(U9 `reconciliation_status`, 격리 사건·귀속 확인), 수집 설정 없음, 대사 조회 실패
- [ ] `service.py`
  - 확정: If-Match, DRAFT, 최신 확인 STALE, 관련 경고와 overrideReason, 부호 상태, 확정 정보, 이력
  - 생성 요청: 끝난 달, 운영 시작 전 400, 잠금 대기 초과 409
- 추적: FR14, FR16, FR17, FR23.1, BR1, BR3, BR4, BR8

### Step 8: 초안 생성과 확정 - 테스트 작성·실행
- [ ] DB 시험: 생성
  - (숙소, 호스트, 월) 묶음, 소유 변경으로 나뉜 정산서
  - 체크아웃 월 경계(KST 자정)
  - 운영 시작 월 이전 제외
  - 생성 전 전액 환불 0원 항목
  - 두 번 생성 멱등(version 불변, FR14.5 예시)
  - 초안 재생성으로 새 환불·거래 반영
  - 실패 주입 뒤 재실행(RUNNING), 한 달 실패가 다른 달을 막지 않음
  - 하한 없을 때 가장 이른 체크아웃 월
- [ ] DB 시험: 확정
  - 부호별 상태(양수·음수·0)
  - version 불일치 409, DRAFT 아님 409
  - STALE 409
  - 관련 경고: 사유 없음 409, 사유 있음 확정·이력
  - 전역 경고만 있으면 확정
  - 대사 조회 실패 503, 수집 설정 없음
- [ ] DB 시험: 동시성 — 서로 다른 두 연결로 동시 생성(중복 0), 잠금을 쥔 동안 생성 요청 409
- [ ] 실행: 단위 명령 2번
- 추적: FR14.1~FR14.5, FR16.1~FR16.4, FR17.1, FR17.4, FR23.1, NFR3.10, NFR3.13, NFR7.39

### Step 9: 확정 후 반영과 지급 기록 - 구현
- [ ] `reflection.py`
  - 미반영 환불·거래 찾기(운영 시작 월·생성 실행 조건)
  - 원인 정산서별 처리: DRAFT 갱신, 없으면 초안, 확정 이후면 환불 조정·늦은 거래 조정
  - 붙일 곳(처리 전 → 다음 처리 전 → 이월 대기)
  - 잠근 뒤 다시 확인, 부호 전이, 이력
  - 1205·1213 한 번 재시도
  - 끝에 점검 6
- [ ] `service.py`
  - 지급·회수 기록(If-Match, 상태, 처리 금액 = 합계, 한 번만)
  - U11용 `add_adjustment`(DISPUTE, 처리 전만, 원인 키 멱등), `get_statement_state`
- [ ] `consistency.py`: 점검 1~6, 확정 정산서 재계산
- 추적: FR18, FR19, BR5, BR6, BR10, NFR4

### Step 10: 확정 후 반영과 지급 기록 - 테스트 작성·실행
- [ ] DB 시험: 예시 재현
  - FR18.3: 전액 −90,000, 부분 −27,000·−18,000
  - FR18.5: 조정만 있는 11월 정산서, 확정 시 RECOVERY_PENDING
  - FR19.1: 50,000 → −50,000 NO_ACTION_REQUIRED → −10,000 RECOVERY_PENDING
  - FR19.4: −60,000 RECOVERY_PENDING
- [ ] DB 시험: 규칙
  - 같은 환불 두 번(조정 1건)
  - 처리 전 정산서에 직접 붙음
  - 지급 완료 뒤 다음 처리 전 정산서로 CARRYOVER, 여러 PAID 건너뛰기
  - 이월 대기 중 연속 부분 환불(리뷰 Major, −18,000)
  - 늦은 거래 조정(Q2): 처리 전·처리 완료·이월 대기, 그 뒤 환불
  - 초기 반영 합산 환불 거래의 확정 후 환불(누적에 합산 포함)
  - 생성 전 달은 건드리지 않음
- [ ] DB 시험: 지급·회수 기록
  - PAYOUT_PENDING에서 PAID, RECOVERY_PENDING에서 RECOVERED, 상태가 맞지 않으면 409, 두 번 기록 409
  - 처리 금액 = 합계, 이력
- [ ] DB 시험: 동시성 — 같은 version 두 번 확정, 지급 기록과 반영 작업 동시(지급 먼저면 다음 정산서)
- [ ] DB 시험: U11 함수 — 처리 전 정산서에 DISPUTE 조정과 부호 전이, 같은 키 멱등, 처리 완료 거부
- [ ] DB 시험: 정합성
  - 모든 시나리오 끝 점검 결과 비어 있음(픽스처)
  - 일부러 어긋난 합계·환불·중복을 점검이 잡음
  - 확정 정산서 재계산 일치
- [ ] DB 시험: 실패 격리 — 한 정산서 실패 주입, 나머지 계속
- [ ] 실행: 단위 명령 2번
- 추적: FR17.2, FR17.3, FR18.1~FR18.5, FR19.1~FR19.5, FR21.3, NFR3.11, NFR4.1~NFR4.3, NFR7.40, NFR7.41

### Step 11: API와 주기 작업 - 구현
- [ ] `auth.py`: `require_host`(typ=HOST만, 403)
- [ ] `api.py`
  - 관리자 경로: 목록(targetMonth·status·overdue·limit·offset), 상세, 초안 생성, 확정, 지급 기록
  - 호스트 경로: 목록, 상세(귀속 호스트·DRAFT 제외, 아니면 404)
  - 엄격 본문 모델, If-Match 해석, ETag
  - 오류 코드(functional-spec 2절)
- [ ] `jobs.py` 주기 실행: 수명 주기 작업, 생성(끝난 달), 반영 작업, 기한 초과 WARN, 종료 대기 30초
- [ ] `startup.py` 연결, `__main__.py`(generate·reflect)
- 추적: FR11.1, FR11.3, FR17.1, FR19.2, FR20, FR22, NFR6.26~NFR6.30, BR7, BR9

### Step 12: API와 주기 작업 - 테스트 작성·실행
- [ ] 권한 시험
  - 관리자 경로 전부 × (토큰 없음 401, HOST·CUSTOMER 403)
  - 호스트 경로 × (ADMIN·CUSTOMER 403)
  - 다른 호스트·초안 404, 목록 분리
  - FR11.3 소유 변경 예시
- [ ] 입력 시험: 모르는 필드, If-Match 없음·형식, 대상 월 형식, 공백만 사유, memo 501자, limit 201 → 400
- [ ] 조회 시험
  - 상세 필드(근거, 수수료율 문자열, 환불 내역 Q4, 조정 원인, 관리자 전용 이력·경고·기한 초과)
  - 목록 필터·정렬, ETag
- [ ] 이력·감사 시험: 확정·지급·조정·생성의 actorType·actorId·reason, 주기 작업 SYSTEM
- [ ] 기한 초과(Q3): 지급 예정일 0시(KST) 경계, `overdue`, WARN, 자동 확정 없음, 그 뒤에도 확정 가능
- [ ] 로그 시험: 생성·반영·기한 초과·실패 줄 필드, 금액·본문 없음
- [ ] 주기 작업 시험: 작업 함수 직접 호출, 꺼짐이면 실행 안 함, 겹침 건너뜀, 종료 대기, 수명 주기 연결
- [ ] 삭제 경로 없음(패키지 소스, 라우터 메서드)
- [ ] 실행: 단위 명령 2번
- 추적: NFR6.26~NFR6.30, NFR5.4, NFR7.42~NFR7.45, FR20.1~FR20.3, FR22.1, FR22.2

### Step 13: 성능 시험 - 작성·실행
- [ ] `perf` 시험 4종(`[perf]` 줄)
  - 생성: 축소판(`scale=reduced`, 호스트 100명·1만 건, 1분), 전체 규모(`SETTLEMENT_PERF_FULL=1`, 1,000명·10만 건, 10분)
  - 재생성: version·항목 불변, 시간 × 1.5 + 1초
  - 반영 작업: 미반영 환불 1,000건 1분
  - 조회: 상세 항목 1,000건, 목록 1,000건 각 1초
- [ ] 생성 질의의 EXPLAIN 확인(전체 스캔 아님). 필요할 때만 0003에 인덱스를 추가합니다.
- [ ] 전체 규모를 한 번 실행합니다(완료 조건). 측정값은 code-summary "성능 측정"에 적습니다.
- 추적: NFR1.4~NFR1.7

### Step 14: 프런트엔드
- 해당 없음(화면 없음).

### Step 15: 환경·빌드 구성
- [ ] 정산 서비스 README에 U10 API, 환경 변수 2개(운영 시작 시각은 공유), 명령줄 실행, 성능 전체 규모 실행 방법을 적습니다. 루트 README는 바꾸지 않습니다.
- [ ] `scripts/verify.sh`와 `.github/workflows/main.yml`은 바꾸지 않습니다.
- 추적: infrastructure-specification 2·3, cicd-pipeline 1

### Step 16: 문서와 추적
- [ ] `code-summary.md`, `source-manifest.json`, `traceability.json`을 작성합니다. 다음을 기록합니다.
  - 요구사항별 시험과 결과
  - 성능 측정(축소판·전체 규모)
  - 설계와 다른 점
- [ ] 최신 통합 브랜치를 다시 병합한 뒤, 다음 두 가지를 기록합니다.
  - `./scripts/verify.sh`(격리 값) 종료 코드 0
  - 기준선 키트 회귀 0건
- [ ] `construction/github-tracking.md` U10 행을 갱신합니다.
- 추적: NFR8.10, NFR8.11

## 설계와 다른 점

- 없음. 각 층은 Testing Contract의 test-after 순서(구현 → 그 층의 시험)를 따릅니다. 데이터 접근과 업무 규칙이 같은 집합체 모듈(`aggregate.py`)에 있어, "Repository / data access" 층은 Step 5~6(읽기)과 Step 7~10(쓰기)에 나눠 넣었습니다.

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
