# U7 CI/CD 설계: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서: `construction/u7-settlement-backfill/nfr-design/`(performance-design, security-design, scalability-design, reliability-design, observability-design, logical-components, reviews/review-01.md), `functional-design/functional-spec.md`(functional-spec), `inception/domain-design/components.md`(components, SettlementBackfill), `inception/contract-design/contract-summary.md`(contract-summary), `scripts/verify.sh`, `scripts/e2e/run-e2e.sh`

`.github/workflows/main.yml`은 바꾸지 않습니다. CI는 `./scripts/verify.sh`를 실행합니다.

## 1. 바뀌는 것

| 파일 | 변경 |
|---|---|
| yeogi-batch `backfill/` | logical-components 1절의 새 클래스 |
| `yeogi-batch/README.md` | 운영 절차와 조회문(새 파일) |
| yeogi-batch 시험 `backfill/` | `BackfillRestorerTest`(판정 표, 환불 합 64비트·int 상한, 본문 필드), `SettlementBackfillFlowTest`(대상, T·환불·월 첫날 경계를 KST JVM에서, 귀속, 결제 사건, 행 불변), `SettlementBackfillJobTest`(전제 거부, 기본 꺼짐, 재실행, 실행 기록, 로그), `SettlementBackfillConcurrencyTest`(두 실행, 취소 두 순서, 잠긴 예약 하나가 있어도 나머지는 기록되고 그 건은 3초대에 실패, 결제 행 NOWAIT 잠금 가능), `SettlementBackfillFailureTest`(기록 실패, 순번 빈틈), `SettlementBackfillPerformanceTest`, `SettlementBackfillRunbookTest`(README 조회문), `SettlementBackfillE2eProducerTest`(끝단 간, 환경 변수가 있을 때만) |
| `settlement-service/src/settlement/source_ingestion/source.py`, `handlers.py` | BR6 |
| settlement-service DB 시험 | `test_handlers.py`, `test_reconciliation.py` 수정·추가 |
| `settlement-service/tests/backfill_e2e/` | 초기 반영 끝단 간 시험(마커 e2e), `conftest.py`(환경 변수가 없으면 건너뜀) |
| `settlement-service/pyproject.toml` | ruff 예외 `"tests/backfill_e2e/**" = ["S101", "S608"]` |
| `scripts/e2e/run-e2e.sh` | 2단계 추가 |

## 2. 끝단 간 2단계 (NFR7.88)

- **위치**: `run-e2e.sh`에서 기존 결과 확인이 모두 통과한 뒤, "끝단 간 검증 통과"를 출력하기 전입니다. 기존 단계가 실패하면 2단계를 실행하지 않고 종료 코드 1입니다. 2단계의 어느 확인이든 실패하면 "끝단 간 검증 실패"와 종료 코드 1입니다. 스키마 정리는 기존 trap을 씁니다.
- **순서**
  1. T를 지금(UTC, 초 단위로 버림)으로 한 번 정합니다: `started_at=$(date -u +%Y-%m-%dT%H:%M:%SZ)`. 기존 시나리오의 실제 결제는 T보다 앞이거나 같은 초일 수 있으므로, 정하기 전에 2초 기다립니다.
  2. 생산자: `./gradlew --no-daemon :yeogi-batch:test --rerun --tests 'com.onerty.yeogi.batch.backfill.SettlementBackfillE2eProducerTest'`를 앞에서 끝까지 실행합니다(로그 `$work/backfill-producer.log`).
  3. Python: `uv run pytest tests/backfill_e2e -m e2e --no-cov -p no:cacheprovider -s --junitxml=$work/pytest-backfill-e2e.xml`
  4. `check_junit`: 생산자(yeogi-batch 시험 결과 XML) 최소 1건, Python 최소 4건. 건너뜀·실패·오류 0건
- **넘기는 값**

| 값 | 생산자 | Python |
|---|---|---|
| T | `SETTLEMENT_BACKFILL_E2E_STARTED_AT` | `SETTLEMENT_OPERATION_STARTED_AT` |
| DB | `DB_URL`, `P6SPY_DB_URL`(`${VERIFY_DB_NAME}_e2e`) | `SETTLEMENT_DB_URL`(`_e2e_stl`), `SETTLEMENT_SOURCE_SCHEMA` |
| 작업 폴더 | `SETTLEMENT_E2E_DIR`(`$work`) | 같음 |

- **결과 파일** `$work/backfill.json`: `reservations`(종류 이름 → 예약 ID·결제 ID·금액·호스트·숙소·체크아웃·결제 시각), `refunds`(종류 이름 → 환불 ID), `events`(초기 반영 사건 수, 재실행 뒤 사건 수), `targets`(초기 반영 대상 수)
- **작업을 켜는 방법**: 시험은 `@SpringBootTest` 속성으로 T만 주고(`enabled`는 꺼짐) `JobLauncher`로 `SettlementBackfillJob`을 직접 실행합니다. Runner는 `SettlementBackfillJobTest`가 확인합니다.
- **단정**: 같은 스키마에 앞 단계의 상태가 남아 있으므로 예약 ID 기준이나 실행 전후 차이로 합니다. 대사 초기 반영 정산 수는 2단계 수집 전 값과의 차이로 비교합니다.
- `SettlementBackfillE2eProducerTest`는 환경 변수가 없으면 건너뜁니다. `verify.sh` 단계 1의 전체 Gradle 시험에서는 건너뛰고 2단계에서만 건너뜀 0건을 요구합니다.

## 3. 검증 순서와 격리 값

- 격리 값: `VERIFY_DB_NAME=yeogi_verify_u7`, `BASELINE_PORT_OFFSET=10`, `VERIFY_REDIS_DB=1`(`BASELINE_REDIS_DB=1`). 실제 개발·운영 DB에는 실행하지 않습니다.
- 배치 시험은 격리 스키마를 다른 시험과 함께 쓰므로, 작업 전체를 실행하는 시험은 다른 시험 데이터보다 훨씬 이른 시험용 T(2020년)를 쓰고 시험 뒤 자기 결제 행을 지웁니다.

| 순서 | 할 일 | 통과 기준 |
|---|---|---|
| 1 | U9 변경과 시험 | 통과 |
| 2 | 배치 구현과 시험 | 통과 |
| 3 | `./scripts/verify.sh` | 종료 코드 0(끝단 간 포함) |
| 4 | 기준선 키트와 `compare.sh` | 회귀 0건 |

## 4. 병합과 되돌리기

- PR 전에 최신 `origin/feature-try-ai-dlc`를 병합합니다. 계약 1.1·1.3절과 U9 규칙 문구의 반영은 Main에 요청합니다(고칠 문장을 PR 본문에 적음). 요청 목록은 완료 조건에 포함합니다.
- 되돌리기는 코드 되돌림뿐입니다(스키마 변경 없음). 이미 기록된 사건은 되돌리지 않습니다.
