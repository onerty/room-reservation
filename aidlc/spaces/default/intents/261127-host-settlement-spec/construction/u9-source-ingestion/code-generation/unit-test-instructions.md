# 단위 테스트 안내: U9 u9-source-ingestion

## 테스트 구성

- **실행기**: U8의 pytest 구성(`settlement-service/pyproject.toml`, `uv`)을 그대로 씁니다. 표시는 세 가지입니다.
  - `db`: 실제 MySQL이 필요한 시험
  - `e2e`: 끝단 간 시험. 기본 실행에서는 빠지고(`addopts -m "not e2e"`), 단계 3에서만 돕니다.
  - 표시가 없으면 DB 없는 단위 시험입니다.
- **DB 없는 시험**: 사건 검증, 설정, 문장 레지스트리·훅, 위치 계산, KST 변환, 대사 계산
- **DB 통합 시험**: 정산 격리 스키마(`${VERIFY_DB_NAME}_stl`)와, 시험이 만드는 기존 스키마 쪽 격리 스키마에서 돕니다.
  - 기존 스키마 쪽에는 아웃박스·결제·환불·예약 표 구조를 Flyway SQL로 만들고, 시험이 아웃박스 행을 직접 넣습니다.
  - U8 `tests/db/conftest.py` 방식을 따릅니다.
- **끝단 간 시험**: Java 생산자(`yeogi-customer` `SettlementE2eProducerTest`)와 pytest(`tests/e2e/`)가 신호 파일로 순서를 맞춥니다. `scripts/e2e/run-e2e.sh`가 둘을 띄웁니다.

## 실행 명령 (작업 공간 루트에서, 쓰인 그대로 실행)

1. DB 없는 단위 시험(이 단위만):

   ```bash
   uv run --directory settlement-service pytest tests/source_ingestion -m "not db and not e2e" --no-cov
   ```

2. 정산 서비스 전체 시험(DB 포함, 커버리지 80% 하한):

   ```bash
   VERIFY_DB_NAME=yeogi_verify_u9 bash scripts/verify-settlement.sh
   ```

3. 끝단 간 단계만(워킹 스켈레톤):

   ```bash
   VERIFY_DB_NAME=yeogi_verify_u9 BASELINE_REDIS_DB=1 SPRING_DATA_REDIS_DATABASE=1 bash scripts/e2e/run-e2e.sh
   ```

4. 전체 검증(단계 1~3):

   ```bash
   VERIFY_DB_NAME=yeogi_verify_u9 BASELINE_PORT_OFFSET=10 BASELINE_REDIS_DB=1 SPRING_DATA_REDIS_DATABASE=1 ./scripts/verify.sh
   ```

## 커버리지 목표

- 정산 서비스 전체 줄 커버리지 80% 하한(`--cov-fail-under=80`)은 그대로이고, 2번 명령에서 검사합니다. 끝단 간 시험은 커버리지에 넣지 않습니다(`--no-cov`).
- Java는 시험 코드만 추가하므로, 변경 줄 커버리지 대상이 아닙니다.

## 목 객체와 대역

- DB는 대역을 쓰지 않습니다. 잠금, 저장점, 자동 증가 순번, JSON 열은 실제 MySQL에서만 확인됩니다.
- DB 오류 주입은 SQLAlchemy 이벤트 훅으로 특정 문장에서 `OperationalError`·`ProgrammingError`·`DataError`를 냅니다.
- 시각은 DB 현재 시각을 씁니다. 빈틈 만료는 시험에서 대기 시간을 1~2초로 설정해 확인합니다.

## 테스트 데이터 관리

- 정산 스키마와 기존 스키마 쪽 격리 스키마는 시험 세션마다 새로 만들고 끝나면 지웁니다(U8 방식).
- 끝단 간 스키마는 `run-e2e.sh`가 만들고 `trap`으로 지웁니다.
- 순번·ID가 겹치지 않도록 시험마다 아웃박스 행을 새로 넣고, 확정 위치를 시험 시작 값 기준으로 비교합니다.

## 구성 요소별 시험 수 (Standard 전략: 구성 요소당 5~8개)

| 구성 요소 | 시험 파일 | 대략 수 |
|---|---|---|
| 설정·스키마 이름 | `test_settings.py` | 6 |
| 사건 검증 | `test_events.py` | 12 |
| 읽기 전용 문장·훅 | `test_source.py` | 6 |
| 마이그레이션·제약 | `test_migrations.py`(추가), `db/test_ingestion_schema.py` | 2 + 5 |
| 수집·빈틈·위치·오류 분류 | `db/test_ingest.py` | 14 |
| 사건 처리(환불·만료·초기 반영·보류) | `db/test_handlers.py` | 16 |
| 관리자 API | `db/test_admin_api.py` | 14 |
| 대사·조회 함수 | `db/test_reconciliation.py`, `db/test_queries.py` | 8 + 5 |
| 주기 작업 | `test_scheduler.py` | 4 |
| 끝단 간 | `e2e/test_skeleton.py`, `SettlementE2eProducerTest` | 5 + 1 |
