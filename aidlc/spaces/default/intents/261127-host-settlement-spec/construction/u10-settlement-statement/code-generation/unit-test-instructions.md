# 단위 테스트 안내: U10 u10-settlement-statement

## 테스트 구성

- **실행기**: U8·U9의 pytest 구성(`settlement-service/pyproject.toml`, `uv`)을 그대로 씁니다. 표시는 네 가지입니다.
  - `db`: 실제 MySQL이 필요한 시험
  - `perf`: 성능 시험. `[perf]` 줄을 출력합니다. 기본 실행에 포함되고, 생성 시험은 축소판으로 돕니다.
  - `e2e`: U9 끝단 간 시험. 기본 실행에서 빠집니다(U10은 추가하지 않음).
  - 표시가 없으면 DB 없는 단위 시험입니다.
- **DB 없는 시험**: 계산, KST 월·지급 예정일, 설정, 경고 분류, 소스 검사(float·Decimal, 삭제 경로)
- **DB 통합 시험**: 정산 격리 스키마(`${VERIFY_DB_NAME}_stl`)에서 돕니다.
  - 원천 거래·원천 환불·격리 사건·귀속 확인 행은 시험이 정산 스키마에 직접 넣습니다. U5·U6 이전이라 시험용 데이터입니다.
  - 대사(`reconciliation_status`)가 기존 스키마 쪽을 읽는 시험은 U9 시험 픽스처의 기존 스키마 대역(`_src`)을 씁니다.

## 실행 명령 (작업 공간 루트에서, 쓰인 그대로 실행)

1. DB 없는 단위 시험(이 단위만):

   ```bash
   uv run --directory settlement-service pytest tests/test_statement_unit.py -m "not db" --no-cov
   ```

2. 정산 서비스 전체 시험(DB 포함, 커버리지 80% 하한, 성능 축소판 포함):

   ```bash
   VERIFY_DB_NAME=yeogi_verify_u10 bash scripts/verify-settlement.sh
   ```

3. 성능 전체 규모(완료 전 한 번, 결과를 code-summary에 기록):

   ```bash
   SETTLEMENT_PERF_FULL=1 VERIFY_DB_NAME=yeogi_verify_u10 bash scripts/verify-settlement.sh
   ```

4. 전체 검증(단계 1~3):

   ```bash
   VERIFY_DB_NAME=yeogi_verify_u10 BASELINE_PORT_OFFSET=10 BASELINE_REDIS_DB=1 VERIFY_REDIS_DB=1 ./scripts/verify.sh
   ```

## 커버리지 목표

- 정산 서비스 전체 줄 커버리지 80% 하한(`--cov-fail-under=80`)은 그대로이고, 2번 명령에서 검사합니다. U10 패키지도 80% 이상을 목표로 하고, code-summary에 패키지 커버리지를 적습니다.

## 목 객체와 대역

- DB는 대역을 쓰지 않습니다. 잠금, version, READ COMMITTED, 유일 제약은 실제 MySQL에서만 확인됩니다.
- 실패 주입은 SQLAlchemy 이벤트 훅으로 특정 정산서의 문장에서 `OperationalError`를 냅니다.
- 오늘 날짜(기한 초과)와 끝난 달은 DB 시각을 인자로 받는 함수로 만들어, 시험에서 시각을 넘겨 확인합니다.
- 두 인스턴스 동시 실행은 서로 다른 두 엔진 연결로 만듭니다.

## 테스트 데이터 관리

- 정산 격리 스키마는 시험 세션마다 새로 만들고 끝나면 지웁니다(U8 방식).
- 시험마다 표를 비웁니다. 순서는 U10 표 → U9 표 → 수수료율 버전이고, 잠금 행은 남깁니다.
- 성능 시험 데이터는 `WITH RECURSIVE`(재귀 한도를 늘림)로 넣습니다.

## 구성 요소별 시험 수 (Standard 전략: 구성 요소당 5~8개)

| 구성 요소 | 시험 파일 | 대략 수 |
|---|---|---|
| 계산·월·설정·소스 검사 | `test_statement_unit.py` | 25 |
| 스키마·제약 | `db/statement/test_schema.py`, `test_migrations.py`(추가) | 6 + 1 |
| 초안 생성·갱신 | `db/statement/test_generation.py` | 10 |
| 확정·대사 경고 | `db/statement/test_confirm.py` | 10 |
| 확정 후 반영·이월·늦은 거래 | `db/statement/test_reflection.py` | 12 |
| 지급·회수·U11 함수·동시성 | `db/statement/test_payout_and_concurrency.py` | 10 |
| 정합성·실패 격리 | `db/statement/test_consistency.py` | 6 |
| API(권한·입력·조회·이력·기한 초과) | `db/statement/test_api.py` | 18 |
| 주기 작업·로그 | `db/statement/test_jobs.py` | 6 |
| 성능 | `db/statement/test_performance.py` | 4 |
