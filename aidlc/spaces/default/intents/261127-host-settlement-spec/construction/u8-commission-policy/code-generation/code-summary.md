# 코드 요약: U8 u8-commission-policy

## 만든 것

Python 정산 서비스(`settlement-service/`)의 공통 골격(설정, DB, 인증, 오류 형식, 요청 ID·로그, 상태 확인, 시작 시 확인, Alembic)과
플랫폼 수수료율 버전 등록·목록 API, 유효 수수료율 조회 모듈(`effective_rate_at`, U9·U10이 씀)입니다.

- 실행: `uv run --directory settlement-service uvicorn settlement.main:app --port 8086` (먼저 `alembic upgrade head`). 자세한 방법은 `settlement-service/README.md`.
- 기술: Python 3.14, uv, FastAPI, SQLAlchemy 2, PyMySQL, Alembic, PyJWT(RS256), pytest, pytest-cov, Ruff.

## 파일

### 새로 만듦 (Step 1~9, 이전 PC에서 작성, 커밋 `e048cd6`·`a553a2d`)

- `settlement-service/pyproject.toml`, `uv.lock`
- 참고: `settlement-service/.gitignore`, `.python-version`, `alembic.ini`도 계획 Step 1에서 이전 PC가 만들었지만(커밋 `a553a2d`), 이 PC에서 작업을 시작할 때 이미 있던 파일로 분류됩니다. 이번 빌드에서는 바꾸지 않았고, 그래서 `source-manifest.json`에도 넣지 않았습니다.
- `settlement-service/src/settlement/`: `config.py`, `db.py`, `auth.py`, `errors.py`, `request_context.py`, `health.py`, `startup.py`, `main.py`
- `settlement-service/src/settlement/commission_policy/`: `models.py`, `repository.py`, `rate.py`, `effective_from.py`, `service.py`, `api.py`
- `settlement-service/migrations/`: `env.py`, `script.py.mako`, `versions/0001_commission_rate_version.py`
- 테스트: `tests/conftest.py`, `tests/test_config.py`, `tests/test_rate.py`, `tests/test_effective_from.py`, `tests/test_migrations.py`, `tests/test_auth.py`, `tests/test_errors_and_logging.py`, `tests/db/conftest.py`, `tests/db/test_schema.py`, `tests/db/test_repository.py`, `tests/db/test_service.py`, `tests/db/test_concurrency.py`

### 이번에 만듦·바꿈 (Step 10~13)

- 새 테스트: `settlement-service/tests/db/test_api_commission_rates.py`(26), `tests/db/test_health_and_startup.py`(9), `tests/db/test_performance.py`(2)
- `settlement-service/tests/test_errors_and_logging.py`: 형식만 맞춤(`ruff format`). 동작 변경 없음
- 새 스크립트 `scripts/verify-settlement.sh`(cicd-pipeline 1절 1~11단계)
- `scripts/verify.sh`: `stage_python` 본문만 `bash scripts/verify-settlement.sh` 호출로 바꿈
- `.github/workflows/main.yml`: `Run Tests` 앞에 `astral-sh/setup-uv@v6`(캐시, `settlement-service/uv.lock` 기준)와 `uv python install`(작업 디렉터리 `settlement-service`) 추가. 트리거·비밀값은 그대로
- 새 문서 `settlement-service/README.md`(환경 변수, 로컬 실행, 시험용 키, 테스트 명령)
- `construction/github-tracking.md`: U8 행을 브랜치 `feature-2/u8-commission-policy`, 상태 "구현 중"으로 갱신

## 주요 구현 결정

- 수수료율은 문자열로만 받고 basis points 정수로 저장합니다(부동소수점 없음, NFR2.1).
- 등록은 한 트랜잭션입니다. 첫 질의로 잠금 행(`settlement_lock`)을 `SELECT ... FOR UPDATE`로 잡은 뒤 DB 시각·개수·중복을 검사하고 저장합니다(BR2.5, NFR3.1). 유일 제약 위반도 중복 409로 바꿉니다.
- 시각은 DB 세션 시간대 UTC로 고정하고, 시간대 없는 값은 받지 않습니다(NFR3.6, ADR-015).
- JWT는 파일 이름이 kid인 공개 키를 시작할 때 읽고, RS256만 받습니다. `exp` 여유는 0초, `iat`는 시계 차이 30초를 허용합니다(계획의 "설계와 다른 점").
- 성능 테스트는 목표의 10배를 실패 조건으로 두고, 측정값과 목표 충족 여부를 `[perf]` 줄로 출력합니다(performance-design 3절).
- "리비전 미적용" 시작 실패 테스트는 공유 격리 스키마의 `alembic_version`을 바꾸지 않고, 코드의 head 리비전을 테스트에서 바꿔(DB보다 새 리비전이 있는 상황) 확인합니다.
- `verify-settlement.sh`는 앱·마이그레이션 URL 모두 `MIGRATION_DB_*` 계정을 우선합니다(격리 스키마를 만든 계정으로 마이그레이션과 테스트를 함). 비밀번호는 Python 표준 라이브러리로 URL 인코딩하고 출력하지 않습니다.

## 테스트와 결과

| 명령 | 결과 |
|---|---|
| `uv run --directory settlement-service pytest -m "not db" tests` | 124 통과, 62 제외(db) |
| `uv run --directory settlement-service ruff check .` / `ruff format --check .` | 통과 / 35개 파일 형식 일치 |
| `VERIFY_DB_NAME=yeogi_verify_u8 ./scripts/verify-settlement.sh` (MySQL 8.4, 격리 스키마 `yeogi_verify_u8_stl`) | 종료 코드 0. 186 통과(실패 0), 줄 커버리지 97.18%(하한 80%) |
| `VERIFY_DB_NAME=yeogi_verify_u8 ./scripts/verify.sh` (전체: Spring 단계 + Python 단계) | 종료 코드 0. Flyway 신규 설치·기존 DB 기준 스키마 일치 2건, Gradle 테스트 23건 실패 0, 변경 Java 줄 없음(U8은 Java를 바꾸지 않음), 정산 186 통과·커버리지 97.18%, 끝단 간 단계는 건너뜀(U9) |
| 기준선 키트 `BASELINE_PORT_OFFSET=10 BASELINE_REDIS_DB=0` (reset → start-apps → run-scenarios → run-batch → stop-apps) | 22 PASS·12 FAIL. `verification/baseline-existing-features.md`의 판정과 비교(`compare.sh`) 회귀 0건, 개선 0건. FL1(BLOCKED)·BA3(NOT TESTED)은 문서에만 있는 항목이라 비교에서 빠짐 |

요구사항별 개별 테스트 명령(작업 공간 루트, 격리 스키마 URL은 `verify-settlement.sh`가 만든 것과 같게 `SETTLEMENT_DB_URL`로 줌):

| 요구사항 | 명령 | 결과 |
|---|---|---|
| FR12.1~FR12.3, NFR3.2, NFR3.3, NFR5.1, NFR5.3, NFR6.1, NFR6.6 | `uv run --directory settlement-service pytest tests/db/test_api_commission_rates.py` | 26 통과 |
| FR12.2, BR2.2~BR3.2, NFR3.3, NFR3.4 | `uv run --directory settlement-service pytest tests/db/test_service.py` | 11 통과 |
| BR2.5, NFR3.1 | `uv run --directory settlement-service pytest tests/db/test_concurrency.py` | 2 통과 |
| BR3.1, NFR1.1(질의 1개·인덱스) | `uv run --directory settlement-service pytest tests/db/test_repository.py` | 5 통과 |
| BR1.2, BR2.4, NFR3.6 | `uv run --directory settlement-service pytest tests/db/test_schema.py` | 7 통과 |
| NFR1.1, NFR1.2(시간) | `uv run --directory settlement-service pytest tests/db/test_performance.py` | 2 통과 |
| NFR3.5, NFR3.8 | `uv run --directory settlement-service pytest tests/db/test_health_and_startup.py` | 9 통과 |
| NFR6.2, NFR6.3, BR4.1, BR4.2 | `uv run --directory settlement-service pytest tests/test_auth.py` | 43 통과 |
| NFR3.7, NFR6.7, NFR6.8, BR4.3 | `uv run --directory settlement-service pytest tests/test_errors_and_logging.py` | 12 통과 |
| BR1.1~BR1.3, NFR2.1 | `uv run --directory settlement-service pytest tests/test_rate.py` | 32 통과 |
| BR2.6 | `uv run --directory settlement-service pytest tests/test_effective_from.py` | 22 통과 |
| NFR6.4, NFR3.5(설정) | `uv run --directory settlement-service pytest tests/test_config.py` | 8 통과 |
| NFR5.2 | `uv run --directory settlement-service pytest tests/test_migrations.py` | 7 통과 |
| NFR6.6(`S608`), 형식 | `uv run --directory settlement-service ruff check .` / `ruff format --check .` | 통과 |
| NFR8.1 | `./scripts/verify.sh`, 기준선 키트 | 위 표 |

성능 측정(로컬 MySQL 8.4, 버전 1,000개):

| 항목 | 측정값 | 목표 | 실패 상한 | 판정 |
|---|---|---|---|---|
| NFR1.1 유효 수수료율 조회 1,000회 | 0.671초 | 2초 | 20초 | 목표 충족 |
| NFR1.2 목록 요청 1건 | 0.016초 | 0.3초 | 3초 | 목표 충족 |
| NFR1.2 등록 요청 1건 | 0.008초 | 0.3초 | 3초 | 목표 충족 |

구성 요소별 테스트 수: 인증 43, 수수료율 값 32, 시각 해석 22, 오류·로그 12, 설정 8, 마이그레이션 7+스키마 7, 저장소 5, 업무 로직 11, 동시성 2, API 26, 상태·시작 확인 9, 성능 2.

## 실행하지 않은 테스트

- 없음. 모든 `db`·`perf` 테스트를 격리 스키마에서 실행했습니다.
- CI 실행: 이 통합 브랜치(`feature-try-ai-dlc`) 대상 PR에는 build CI가 돌지 않습니다(#28 결정). 추가한 uv 단계는 통합 브랜치 push와 `dev` 대상 PR에서 처음 실행됩니다.

## 계획과 다른 점

- 없음. 계획 Step 1~13을 그대로 구현했습니다. Step 11(프런트엔드)은 해당 없음.
- 검증 실행 환경: 이 PC에서는 앱 계정에 격리 스키마를 만들 권한이 없었습니다. 그래서 사람 승인(메시지 df9605c1)에 따라 이번 검증 실행 때만 셸 환경 변수 `MIGRATION_DB_USERNAME=root`를 줬습니다. 이 설정은 이번 검증 실행에만 한정합니다(사람 지시, 메시지 8c97d78b). 스크립트, 앱 실행 설정(`SETTLEMENT_*`), `.env`, README 어디에도 root 계정을 넣지 않았습니다.

## 검증의 한계

- 독립 검증의 한계: 아키텍처 리뷰어에게는 DB 접속 정보가 없었습니다. 그래서 DB 테스트, `verify-settlement.sh`, `verify.sh`, 기준선 키트를 리뷰어가 다시 실행하지 않았습니다. 리뷰어는 DB 없는 테스트, 린트·형식 검사, DB 테스트 수집을 직접 실행했습니다. DB가 필요한 결과는 구현자가 실행한 로그(`build/verify-u8.log`, `build/verify-settlement-u8.log`, `build/baseline/results.tsv`)와 AI-DLC 단위 확인 검증(`./scripts/verify.sh` 종료 코드 0, 2026-11-28T15:42Z)으로만 확인했습니다. 두 실행 모두 같은 PC, 같은 구현자 환경에서 했습니다.
