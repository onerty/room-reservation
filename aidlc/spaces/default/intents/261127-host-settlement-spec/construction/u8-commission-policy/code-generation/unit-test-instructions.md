# 단위 테스트 안내: U8 u8-commission-policy

## 테스트 구성

- 실행기: pytest(`settlement-service/pyproject.toml`의 `[tool.pytest.ini_options]`), 커버리지 pytest-cov, API 호출 FastAPI TestClient(httpx).
- 의존성 설치: `uv sync --locked --directory settlement-service` (Python 3.14, `.python-version`).
- 마커
  - `db`: 실제 MySQL의 정산 격리 스키마가 필요합니다. `SETTLEMENT_DB_URL`이 없으면 건너뛰지 않고 오류로 실패합니다.
  - `perf`: 성능 측정(`db`와 함께 붙음). 실패 조건은 목표의 10배 상한입니다.
- 시험용 RSA 키는 테스트가 실행 중에 만들고 지웁니다. 키 파일이나 비밀값이 필요 없습니다.

## 실행 명령 (작업 공간 루트에서, 쓰인 그대로 실행)

1. DB 없는 단위 테스트(빌드 중에도 실행):

   ```bash
   uv run --directory settlement-service pytest -m "not db" tests
   ```

2. 린트와 형식 검사:

   ```bash
   uv run --directory settlement-service ruff check . && uv run --directory settlement-service ruff format --check .
   ```

3. U8 전체 테스트(DB 포함, 격리 스키마 생성·마이그레이션·커버리지 80% 하한까지). `.env` 또는 환경 변수의 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`(선택: `MIGRATION_DB_*`, `VERIFY_DB_NAME`, `MYSQL_CONTAINER`)를 씁니다:

   ```bash
   ./scripts/verify-settlement.sh
   ```

   - #13·#25는 PR #30으로 병합되었습니다(2026-11-28). 다른 작업 공간과 겹치지 않게 이 브랜치에서는 `VERIFY_DB_NAME=yeogi_verify_u8 ./scripts/verify-settlement.sh`로 실행합니다(#13 격리 규칙).
   - 이 명령의 마지막 단계가 커버리지 하한 검사입니다. 그 뒤에 다른 단계가 없으므로, 모든 테스트가 통과하고 커버리지만 부족하면 종료 코드로 구분해 결과에 적습니다.

## 커버리지 목표

- `feature` 범위 하한: `settlement` 패키지 줄 커버리지 80%(3번 명령의 `--cov-fail-under=80`). 정산 서비스 패키지는 지금 U8 코드뿐이라 이 Unit의 테스트로 판정합니다. Build and Test는 전체 검증(`./scripts/verify.sh`)에서 다시 확인합니다.
- 1번 명령(DB 없음)만으로는 저장소·서비스·API 경로가 실행되지 않아 80%에 못 미칩니다. 1번 명령에는 하한을 걸지 않습니다.

## 목 객체와 대역

- DB는 대역을 쓰지 않습니다. 잠금, 유일 제약, 시간대 동작은 실제 MySQL에서만 확인됩니다(TS-U8-8).
- 저장 직전 오류와 닫힌 연결은 SQLAlchemy 세션 이벤트나 연결 무효화로 일으킵니다.
- 토큰은 테스트 도우미가 시험용 개인 키로 발급합니다. IdentityAccess(U3)를 호출하지 않습니다.

## 테스트 데이터 관리

- 3번 명령이 매번 새 정산 격리 스키마(`${VERIFY_DB_NAME:-yeogi_verify}_stl`)를 만들고 끝나면 지웁니다.
- `db` 테스트는 각 테스트가 끝날 때 `commission_rate_version` 행을 지웁니다(테스트 정리 코드이며 마이그레이션이 아닙니다). `settlement_lock` 행은 유지합니다.
- 동시성 테스트는 연결을 2개 따로 열어 실제로 겹치게 실행합니다.

## 구성 요소별 테스트 수 (Standard 전략: 구성 요소당 5~8개 이상)

| 구성 요소 | 테스트 파일 | 대략 수 |
|---|---|---|
| 수수료율 값·시각 해석 | `tests/test_rate.py`, `tests/test_effective_from.py` | 18 |
| 인증 | `tests/test_auth.py` | 22 |
| 오류·요청 문맥·로그 | `tests/test_errors_and_logging.py` | 5 |
| 마이그레이션 | `tests/test_migrations.py`, `tests/db/test_schema.py` | 7 |
| 저장소 | `tests/db/test_repository.py` | 5 |
| 업무 로직·동시성 | `tests/db/test_service.py`, `tests/db/test_concurrency.py` | 12 |
| API | `tests/db/test_api_commission_rates.py` | 14 |
| 상태 확인·시작 확인 | `tests/db/test_health_and_startup.py` | 6 |
| 성능 | `tests/db/test_performance.py` | 2 |
