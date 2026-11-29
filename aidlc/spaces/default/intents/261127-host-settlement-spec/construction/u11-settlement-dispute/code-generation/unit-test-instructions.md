# 단위 테스트 안내: U11 u11-settlement-dispute

## 테스트 구성

- **실행기**: 정산 서비스의 기존 pytest 구성을 그대로 씁니다. 단계는 `scripts/verify-settlement.sh`가 정합니다.
  - ruff 검사·형식
  - `alembic upgrade head`
  - `pytest --cov=settlement --cov-fail-under=80`
- **DB 시험**: `tests/db/` 아래 시험은 정산 격리 스키마(`${VERIFY_DB_NAME}_stl`)에서 돕니다. `tests/db/conftest.py`가 시험마다 표를 정리합니다.
- **자동 점검**: `tests/db/statement/dispute/`는 다음 두 점검을 모든 시험 끝에 확인합니다. `allow_inconsistency` 표시가 있는 시험은 둘 다 건너뜁니다.
  - U10 conftest의 자동 정합성 점검(물려받음)
  - U11 conftest의 `check_disputes`
- **시험 파일**: `tests/db/statement/dispute/` 아래
  - `test_dispute_flow.py`
  - `test_dispute_api.py`
  - `test_dispute_concurrency.py`
  - `test_dispute_failure.py`
  - `test_dispute_consistency.py`
  - `test_dispute_performance.py`
  - `test_dispute_source.py`(DB 없음)

## 실행 명령 (작업 공간 루트에서, 쓰인 그대로 실행)

1. 정산 서비스 전체(린트·마이그레이션·pytest·커버리지):

   ```bash
   VERIFY_DB_NAME=yeogi_verify_u11 bash scripts/verify-settlement.sh
   ```

2. U11 시험만(정산 DB 환경 변수 `SETTLEMENT_DB_URL`이 준비된 상태에서, `settlement-service/`에서):

   ```bash
   uv run pytest tests/db/statement/dispute --no-cov
   ```

3. 전체 검증(단계 1~3):

   ```bash
   VERIFY_DB_NAME=yeogi_verify_u11 BASELINE_PORT_OFFSET=10 VERIFY_REDIS_DB=1 ./scripts/verify.sh
   ```

4. 기준선 키트(같은 격리 값, `BASELINE_REDIS_DB=1`): reset → start-apps → run-scenarios → run-batch → stop-apps, 그다음 `compare.sh`

## 커버리지 목표

- 정산 서비스 Python 커버리지 하한 80%를 지킵니다(현재 95%대). `dispute` 패키지는 90% 이상을 목표로 합니다.

## 목 객체와 대역

- DB는 대역을 쓰지 않습니다. 잠금, 트랜잭션, 외래 키, CHECK는 실제 MySQL에서 확인합니다.
- 실패 주입은 pytest `monkeypatch`로 `dispute.service`의 이력 저장 함수를 실패시킵니다.
- 경합 순서는 두 세션(U10 `statement_session_factory`)과 스레드·이벤트로 고정합니다.
- 토큰은 U10 API 시험과 같은 시험용 발급 도구를 씁니다(HOST·ADMIN·CUSTOMER, 없는 토큰).

## 테스트 데이터 관리

- 원천 거래·정산서는 U10 conftest 픽스처(`tx`, `generate`, `statement`, `confirm`, `pay`)로 만듭니다.
- 이의는 서비스나 API로 만듭니다. 시험이 끝나면 `tests/db/conftest.py`가 정리합니다(정리 순서에 U11 표 포함).

## 구성 요소별 시험 수 (Standard 전략: 구성 요소당 5~8개)

| 구성 요소 | 시험 파일 | 대략 수 |
|---|---|---|
| 흐름·상태 | `test_dispute_flow.py` | 8 |
| API·권한·입력 | `test_dispute_api.py` | 8 |
| 경합 | `test_dispute_concurrency.py` | 5 |
| 실패 주입 | `test_dispute_failure.py` | 2 |
| 정합성 점검 | `test_dispute_consistency.py` | 5 |
| 성능 | `test_dispute_performance.py` | 1 |
| 삭제 경로 없음 | `test_dispute_source.py` | 1 |
| 마이그레이션·스키마 | 기존 `test_migrations.py`·`test_schema.py` 갱신 | 기존 |
