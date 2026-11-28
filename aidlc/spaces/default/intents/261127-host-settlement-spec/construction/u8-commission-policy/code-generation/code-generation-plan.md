# 코드 생성 계획: U8 u8-commission-policy

## Summary

- Builds: Python 정산 서비스 골격(설정, DB, 인증, 오류, 상태 확인, Alembic)과 수수료율 버전 등록·목록 API, 유효 수수료율 조회 모듈
- Touches: 새 디렉터리 `settlement-service/`, 새 스크립트 `scripts/verify-settlement.sh`, `scripts/verify.sh`의 `stage_python` 본문, `.github/workflows/main.yml`(uv 설치 단계)
- Tests: pytest 약 70개(DB 없는 단위 테스트 약 30개, 실제 MySQL 통합 테스트 약 40개: 저장소, 서비스, API, 인증, 동시성, 시작 확인, 로그, 성능)

## 근거

> 근거 문서: `construction/u8-commission-policy/functional-design/`(entities.md, rules.md, functional-spec.md), `construction/u8-commission-policy/nfr-requirements/`, `construction/u8-commission-policy/nfr-design/`, `construction/u8-commission-policy/infrastructure-design/`, `inception/contract-design/contract-summary.md`(C4, C7, C9), `inception/units-generation/unit-of-work.md`(U8), `inception/requirements-analysis/requirements.md`(FR11.2, FR12, NFR2, NFR3, NFR5, NFR6, NFR8)
>
> 사용자 스토리 단계는 실행하지 않았으므로 각 단계는 요구사항(FR·NFR)과 업무 규칙(BR)으로 추적합니다.

## 진행 조건

- **#13·#25 반영 확인**: 두 이슈를 고친 PR #30이 2026-11-28 12:04 UTC에 `feature-try-ai-dlc`에 병합되었습니다(사람이 완료를 알리고 확인 후 진행을 지시, 메시지 48f81f53). 빌드를 시작하기 전에 단위 브랜치에 최신 `origin/feature-try-ai-dlc`(PR #30 포함)를 병합합니다.
- 그래서 빌드 중에 DB 통합 테스트(`db`)도 실행합니다. 다른 작업 공간과 겹치지 않게 `VERIFY_DB_NAME`을 이 브랜치 전용 값(`yeogi_verify_u8`)으로 주고 실행합니다(#13 격리 규칙). `./scripts/verify.sh` 전체와 기준선 키트는 코드 생성이 끝난 뒤, PR을 열기 전에 실행합니다.
- 사람의 파일(`.env.sample`, `.gitignore`, `README.md`)은 바꾸지 않습니다. 환경 변수 이름과 실행 방법은 새 파일 `settlement-service/README.md`에 적고, Python 전용 무시 목록은 새 파일 `settlement-service/.gitignore`에 둡니다(infrastructure-specification의 ".env.sample에 이름 추가"는 이 방식으로 대신합니다).

## 단계

### Step 1: 프로젝트 구조와 설정 골격
- [ ] `settlement-service/.python-version`(`3.14`), `pyproject.toml`(`requires-python = ">=3.14,<3.15"`, 의존성: fastapi, uvicorn, sqlalchemy 2.x, pymysql, cryptography, pyjwt, alembic / 개발 의존성: pytest, pytest-cov, httpx, ruff), Ruff 설정(`S608` 포함 보안 규칙 `S`, 기본 규칙), pytest 설정(마커 `db`, `perf`), `uv.lock` 생성(`uv lock`)
- [ ] `settlement-service/.gitignore`(`.venv/`, `__pycache__/`, `.coverage`, `htmlcov/`, `local-keys/`)
- [ ] 패키지 `settlement-service/src/settlement/`의 `config.py`: 환경 변수 `SETTLEMENT_DB_URL`, `SETTLEMENT_MIGRATION_DB_URL`(없으면 앱 URL), `SETTLEMENT_JWT_PUBLIC_KEYS_DIR` 읽기, 필수 값 누락 시 설정 오류, 비밀번호를 가린 URL 표시 함수 (NFR6.4, NFR3.5, TS-U8-11)
- 추적: TS-U8-1~TS-U8-5, TS-U8-9, NFR6.4

### Step 2: 테스트 실행기 준비와 단위 범위 명령 기록
- [ ] `settlement-service/tests/conftest.py`: DB 없는 공통 픽스처(시험용 RSA 키 쌍을 실행 중 생성해 임시 디렉터리에 `<kid>.pem`으로 저장, 토큰 발급 도우미). DB 픽스처는 `SETTLEMENT_DB_URL`이 없으면 건너뛰지 않고 오류를 냅니다
- [ ] 빈 테스트 1개로 `uv run --directory settlement-service pytest -m "not db"`가 실행되는지 확인(`unit-test-instructions.md`의 명령)
- 추적: 구현 단계 Testing Standards

### Step 3: 데이터 모델과 마이그레이션 - 구현
- [ ] `db.py`: 엔진(풀 5, 초과 5, pre-ping, 1시간 교체, 연결 대기 5초), 연결마다 `SET time_zone = '+00:00'`, 요청 단위 세션 의존성(정상 커밋, 예외 롤백), 시간대 있는 UTC만 받는 시각 타입(DB에는 시간대 없는 UTC 저장), DB 현재 UTC 시각 읽기(`UTC_TIMESTAMP(6)`), 이름 잠금 행 획득 함수 (reliability-design 1·2·5절, NFR3.3, NFR3.6)
- [ ] `commission_policy/models.py`: 표 `commission_rate_version` — 컬럼 `id`(대리 키, 자동 증가), `rate_basis_points`(정수, NOT NULL, 검사 제약 0~9999), `effective_from`(초 단위 UTC 시각, NOT NULL, 유일 인덱스 `uq_commission_rate_version_effective_from`), `created_by`(문자열 64, NOT NULL), `created_at`(마이크로초 UTC 시각, NOT NULL) (entities.md CommissionRateVersion, BR1.2, BR2.4, BR2.7, NFR1.1)
- [ ] `db.py`의 표 `settlement_lock` — 컬럼 `name`(문자열 64, 기본 키) (scalability-design 1절, BR2.5, NFR3.1)
- [ ] Alembic 설정: `settlement-service/alembic.ini`, `migrations/env.py`(`SETTLEMENT_MIGRATION_DB_URL` 사용, 세션 시간대 UTC), `migrations/script.py.mako`, 첫 리비전 `migrations/versions/0001_commission_rate_version.py`: 위 두 표 생성, `settlement_lock`에 행 `commission_rate_registration` 추가. `upgrade`에 삭제 구문 없음 (TS-U8-6, NFR5.2)
- 추적: entities.md, BR1.2, BR2.4, BR2.5, BR2.7, NFR3.1, NFR3.3, NFR3.6, NFR5.2

### Step 4: 데이터 모델과 마이그레이션 - 테스트 작성·실행
- [ ] `tests/test_migrations.py`(DB 없음): 모든 리비전 파일의 `upgrade`에 `drop_table`, `drop_column`, `DELETE`, `TRUNCATE`가 없는지 검사 (NFR5.2)
- [ ] `tests/db/test_schema.py`(`db`): 세션 시간대 `+00:00`, KST 오프셋 시각을 저장하면 UTC로 저장·조회됨, 시간대 없는 값 저장 시 오류, 검사 제약(10000 거부), 유일 제약, `settlement_lock` 행 존재 (NFR3.6, BR1.2, BR2.4)
- [ ] 실행: DB 없는 테스트만 실행. `db` 테스트는 #13·#25 병합 후 실행

### Step 5: 저장소 - 구현
- [ ] `commission_policy/repository.py`: 추가(`add`), 전체 목록(적용 시작 시각 내림차순), 개수, 같은 시각 존재 여부, 시각 t 이하 중 가장 늦은 버전 1건 조회. 수정·삭제 함수 없음 (BR2.1, BR3.1, NFR5.1, NFR1.1)
- 추적: BR2.1, BR3.1, NFR1.1, NFR5.1

### Step 6: 저장소 - 테스트 작성·실행
- [ ] `tests/db/test_repository.py`(`db`): 추가·목록 순서, 경계 포함 조회(t == effectiveFrom), 이른 시각 조회 없음, 질의 1개 확인(SQLAlchemy 실행 이벤트로 셈), 실행 계획에 유일 인덱스 사용 (BR3.1, NFR1.1)
- [ ] 실행: #13·#25 병합 후

### Step 7: 업무 로직 - 구현
- [ ] `commission_policy/rate.py`: `CommissionRate` 값 객체(문자열 패턴 `^\d{1,2}(\.\d{1,2})?$` 검증, 정수부·소수부 문자열 분해로 basis points 변환, 앞자리 0 표기("05", "00.5")는 패턴대로 허용하고 같은 값으로 변환, 출력은 항상 소수 둘째 자리) (BR1.1~BR1.3, NFR2.1)
- [ ] `commission_policy/effective_from.py`: ISO 8601 문자열 해석, 시간대 필수, 소수 초 거부, 연도 2000~2099, UTC 정규화 (BR2.6, security-design 3절)
- [ ] `commission_policy/service.py`: 등록 — 트랜잭션 첫 질의로 잠금 행 `SELECT ... FOR UPDATE` → DB 현재 시각 → 기존 개수 → 시각 검사(BR2.2, 첫 버전 예외 BR2.3) → 같은 시각 검사(BR2.4) → 저장, 유일 제약 위반을 중복 409로 변환. 목록. `effective_rate_at(session, at) -> RateVersion`(시간대 없는 at은 즉시 오류, 없으면 `NoEffectiveRate`, DB 오류는 그대로 전파). 오류 타입 `RegistrationConflict(code)`, `NoEffectiveRate` (BR2.1~BR2.5, BR2.7, BR3.1, BR3.2, NFR3.1, NFR3.4)
- 추적: FR12.1, FR12.2, FR12.3, BR1.1~BR3.2, NFR2.1, NFR3.1, NFR3.4

### Step 8: 업무 로직 - 테스트 작성·실행
- [ ] `tests/test_rate.py`(DB 없음): "0"→0, "0.01"→1, "10.5"→1050, "99.99"→9999, "05"→500, 출력 "10.50"·"0.00", 거부: "100", "100.00", "-1", "10.555", "", " 10", 숫자 타입 (BR1.1~BR1.3, NFR2.1)
- [ ] `tests/test_effective_from.py`(DB 없음): `Z`·`+09:00` 허용과 UTC 변환, 시간대 없음·소수 초·1999년·2100년 거부 (BR2.6)
- [ ] `tests/db/test_service.py`(`db`): FR12.2 예시(10/1 10%, 11/1 12%, 10/15 → 10%), 첫 버전 과거 시각 허용, 버전이 있을 때 과거·현재 시각 거부(`ALREADY_EFFECTIVE`), 같은 미래 시각 거부(`DUPLICATE`), 두 조건이 함께면 `ALREADY_EFFECTIVE`, 버전 없음·첫 버전보다 이른 시각 `NoEffectiveRate`, 시간대 없는 at 오류, 저장 직전 오류 주입 시 저장 없음, 닫힌 연결에서 DB 오류가 `NoEffectiveRate`와 구분됨 (FR12.1~FR12.3, BR2.2~BR3.2, NFR3.3, NFR3.4)
- [ ] `tests/db/test_concurrency.py`(`db`): 버전 없음 상태에서 서로 다른 과거 시각 등록 2건 동시 → 201 1건·409 1건·저장 1건, 같은 미래 시각 2건 동시 → 1건만 저장 (NFR3.1)
- [ ] 실행: DB 없는 테스트 실행. `db` 테스트는 #13·#25 병합 후

### Step 9: API·공통 골격 - 구현
- [ ] `auth.py`: 시작 시 공개 키 적재(`*.pem`, 파일 이름=kid, kid 형식 `^[A-Za-z0-9_.-]{1,64}$`, RSA 2048비트 이상, 0개·형식 오류 시 시작 실패), 토큰 검증(헤더 alg RS256·kid 확인 → 메모리 키 표 조회 → RS256 고정 검증, iss `yeogi-identity`, exp 여유 0초, iat는 시계 차이를 감안해 30초 여유, 필수 클레임 sub(1~64자)·typ·iat·exp·jti, typ 목록, HOST의 hostId 양의 정수), 요청자 값, 관리자 확인 의존성 (security-design 1·2절, BR4.1, BR4.2, NFR6.1~NFR6.3)
- [ ] `errors.py`: 오류 코드표(400 `VALIDATION_ERROR`, 401 `UNAUTHORIZED`, 403 `FORBIDDEN`, 404 `NOT_FOUND`, 405 `METHOD_NOT_ALLOWED`, 409 규칙별, 500 `INTERNAL_ERROR`), 프레임워크 검증 오류 422를 400으로 변환, 500 응답에 내부 정보 없음 (BR4.3, NFR6.7)
- [ ] `request_context.py`: 요청마다 서비스가 요청 ID 생성(들어온 헤더 무시), 응답 헤더 `X-Request-ID`, 로그 필터, 로그 형식, 로그 값의 줄바꿈 제거 (observability-design 1절, NFR3.7)
- [ ] `commission_policy/api.py`: `POST /api/v1/admin/commission-rates`(엄격 요청 모델, 모르는 필드 금지, 201 응답), `GET /api/v1/admin/commission-rates`, 등록 성공·거부 로그(`commission_rate.registered`, `commission_rate.rejected`), 인증 거부 로그(`auth.rejected` reason) (C7, WF1, WF2, NFR5.3, NFR6.6, NFR6.8)
- [ ] `health.py`: `GET /health`(DB `SELECT 1`, 200/503, 인증 없음) (NFR3.8)
- [ ] `startup.py`와 `main.py`: 앱 생성 함수, 시작 시 확인(설정 → 키 → DB 연결 → Alembic 리비전이 head와 같음), 실패 시 원인 출력 후 종료 (reliability-design 4절, NFR3.5)
- 추적: FR11.2, FR12.1, BR4.1~BR4.3, NFR3.5, NFR3.7, NFR3.8, NFR5.3, NFR6.1~NFR6.8

### Step 10: API·공통 골격 - 테스트 작성·실행
- [ ] `tests/test_auth.py`(DB 없음): 정상 ADMIN·HOST 토큰, 토큰 없음, Bearer 형식 오류, alg none, HS256(공개 키를 비밀 키로 서명), kid 없음, 형식이 틀린 kid(`../x`), 모르는 kid, 만료 1초 경과, iat 미래 31초, iss 다름, sub·typ·iat·exp·jti 각각 누락, sub 65자, typ 목록 밖, HOST hostId 없음, 두 kid 키 모두 성공, 빈 키 디렉터리·형식 오류 파일·1,024비트 키로 적재 실패 (NFR6.2, NFR6.3, BR4.2)
- [ ] `tests/test_errors_and_logging.py`(DB 없음, 테스트용 경로 사용): 422→400 변환, 500 응답 본문과 `X-Request-ID`가 ERROR 로그와 같음, 들어온 `X-Request-ID` 무시, 401 로그에 reason이 있고 토큰 문자열 없음 (NFR3.7, NFR6.7, NFR6.8)
- [ ] `tests/db/test_api_commission_rates.py`(`db`): ADMIN 등록 201·목록 200(내림차순, rate "10.50", `Z` 표기), CUSTOMER·HOST 403, 토큰 없음 401, 모르는 필드·null·숫자 rate·시간대 없음 400, 409 두 종류, 같은 본문 재전송 409·저장 1건, PUT·PATCH·DELETE 405, 등록 로그 필드 (FR12.1~FR12.3, NFR3.2, NFR5.1, NFR5.3, NFR6.1, NFR6.6)
- [ ] `tests/db/test_health_and_startup.py`(`db`): `/health` 200, 잘못된 DB URL에서 503, 시작 확인 실패(설정 누락, 키 없음, DB 접속 불가, 리비전 미적용) (NFR3.5, NFR3.8)
- [ ] `tests/db/test_performance.py`(`db`, `perf`): 버전 1,000개 생성 후 무작위 시각 1,000회 조회 시간 측정(20초 초과 시 실패, 측정값 출력), 목록·등록 요청 시간 측정(3초 초과 시 실패) (NFR1.1, NFR1.2, performance-design 3절)
- [ ] 실행: DB 없는 테스트 실행. `db` 테스트는 #13·#25 병합 후

### Step 11: 프런트엔드
- 해당 없음. 프런트엔드가 없습니다(unit-of-work U8, contract C7 관리자 클라이언트는 범위 밖).

### Step 12: 환경·빌드 구성
- [ ] 새 스크립트 `scripts/verify-settlement.sh`: cicd-pipeline 1절 1~11단계(`pyproject.toml` 없으면 건너뜀 한 줄, `uv` 확인, `DB_URL` 해석, 정산 격리 스키마 `${VERIFY_DB_NAME:-yeogi_verify}_stl` 이름 검사·생성·`trap` 정리, `SETTLEMENT_DB_URL`·`SETTLEMENT_MIGRATION_DB_URL` 생성(URL 인코딩, 앱·마이그레이션 URL 모두 `MIGRATION_DB_*` 계정 우선·없으면 `DB_*`), `uv sync --locked`, `ruff check`, `ruff format --check`, `alembic upgrade head`, `pytest --cov=settlement --cov-fail-under=80`). `.env` 읽기는 `verify.sh`와 같은 방식. `mysql_cli`는 `scripts/migration/mysql-cli.sh`를 그대로 씀
- [ ] `scripts/verify.sh`의 `stage_python` 본문만 `bash scripts/verify-settlement.sh` 호출로 바꿈. `stage_spring`, `stage_e2e`, 호출 순서는 그대로 (NFR8.1, TS-U8-12)
- [ ] `.github/workflows/main.yml`: `Run Tests` 앞에 `astral-sh/setup-uv` 단계(캐시, `settlement-service/uv.lock` 기준)와 `uv python install`(작업 디렉터리 `settlement-service`) 추가. 트리거·비밀값은 그대로 (TS-U8-13)
- 추적: TS-U8-12, TS-U8-13, NFR8.1, NFR6.4

### Step 13: 문서와 추적
- [ ] 새 파일 `settlement-service/README.md`: 환경 변수 표, 로컬 실행(`alembic upgrade head` 후 `uvicorn`, 포트 8086), 시험용 키 만드는 법, 테스트 명령
- [ ] `code-summary.md`, `source-manifest.json`, `traceability.json` 작성(Step 5 산출물). 실행하지 않은 `db` 테스트와 이유 기록
- [ ] `construction/github-tracking.md`의 U8 행을 브랜치 `feature-2/u8-commission-policy`, 상태 "구현 중"으로 갱신

## 설계와 다른 점

- `iat` 검증에 30초 여유를 둡니다. NFR6.2는 `exp`만 여유 0초로 정했고, NFR Design 검토에서 `iat` 여유 0초는 시계 차이로 방금 발급한 토큰을 거부할 수 있다는 지적이 있었습니다(security-design 1절 4단계의 "여유 시간 0초"를 `exp`에만 적용).
- 잠금 행 읽기를 등록 트랜잭션의 첫 질의로 둡니다. NFR Design 검토 지적(REPEATABLE READ 스냅샷이 잠금 전에 만들어지면 개수·중복 검사가 낡은 값을 볼 수 있음)을 반영했습니다.
- `.env.sample`을 고치지 않고 `settlement-service/README.md`에 환경 변수를 적습니다(사람의 파일 보호).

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
