# 코드 요약: U9 u9-source-ingestion

## 만든 것

정산 서비스(Python)에 원천 거래 수집과 대사를 만들었습니다.
- 기존 서비스 스키마의 아웃박스(`settlement_event`)를 순번 순서로 읽습니다. 사건마다 원천 거래, 원천 환불, 미결제 만료, 상태 이력, 귀속 확인 건을 정산 스키마에 한 번만 저장합니다(FR13.1, FR14.4, FR22.1, FR23.3).
- 원천 거래에는 결제 시각에 유효한 수수료율 버전(U8)을 고정합니다. 유효한 버전이 없으면 충돌로 격리하고, 관리자가 기존 버전을 지정해 다시 처리합니다(BR4.2, 사람 결정 179f1a85).
- 늦게 커밋된 낮은 순번은 빈틈(PENDING)으로 기다립니다. 대기 시간이 지나면 만료(EXPIRED)로 두고, 늦게 도착하면 해결합니다. 롤백된 순번은 관리자가 확인합니다(BR1).
- 사건 하나의 오류는 그 사건만 격리하고(MALFORMED·CONFLICT), 같은 예약의 이후 사건은 보류(HELD)합니다. 보류는 실행마다 다시 시도합니다(BR3).
- 관리자 API 6개와 대사(네 범주, KST 날짜), 정산서 쪽 조회 함수를 만들었습니다(C7, C9, BR9, BR10).
- 끝단 간 워킹 스켈레톤을 만들었습니다. 경로는 Spring 트랜잭션 → 아웃박스 → Python 수집 → 원천 거래이고, `verify.sh` 단계 3으로 실행합니다(NFR7.35).

정리하면 다음과 같습니다.
- 위치: `settlement-service/src/settlement/source_ingestion/`(새 패키지), Alembic `0002_source_ingestion`, `scripts/e2e/run-e2e.sh`, `yeogi-customer` 시험 `SettlementE2eProducerTest`
- 기술: Python 3.14, FastAPI, SQLAlchemy 2, pydantic 2(엄격 모델), PyMySQL, Alembic. 새 의존성은 없습니다.
- 기존 서비스의 운영 코드는 바꾸지 않았습니다. Java 쪽에서는 시험 파일 하나만 추가했습니다(NFR8.9).

## 파일

### 새로 만듦

- `source_ingestion/`
  - `settings.py`: 환경 변수 6개, 스키마 이름 검증
  - `models.py`: 표 10개의 ORM
  - `source.py`: 기존 스키마 문장 목록(잠금 없는 SELECT), 실행 전 훅
  - `events.py`: 사건 5종의 엄격 모델
  - `handlers.py`: 사건별 반영 규칙
  - `ingest.py`: 실행 한 번(잠금, 빈틈, 저장점, 보류 재시도, 위치, 로그)
  - `admin.py`: 관리자 처리
  - `reconciliation.py`: 대사
  - `queries.py`: 정산서 쪽 조회
  - `api.py`: 관리자 라우터
  - `scheduler.py`: 주기 수집
  - `__main__.py`: 한 번 실행하는 명령줄
- `migrations/versions/0002_source_ingestion.py`(만들기만 함, 기존 표 변경 없음)
- `scripts/e2e/run-e2e.sh`
- 시험: 아래 "요구사항별 테스트와 결과" 표에 있습니다.

### 바꿈

- `startup.py`: 수집 설정 읽기, 기존 스키마 훅, 라우터, 수명 주기의 주기 수집과 종료 대기
- `migrations/env.py`, `tests/db/test_schema.py`, `tests/test_migrations.py`: U9 모델과 0002 반영
- `tests/db/conftest.py`: 시험 정리에 U9 표 추가
- `pyproject.toml`
  - `e2e` 표시와 `addopts -m "not e2e"`
  - 린트 예외 S608을 `tests/db/**`·`tests/e2e/**`에만 둠. 시험이 만든 격리 스키마 이름과 고정 표 이름으로 SQL을 만들고, 값은 바인드 변수로 넣기 때문입니다.
- `scripts/verify.sh`: `stage_e2e`가 `scripts/e2e/run-e2e.sh`를 부름
- `settlement-service/README.md`: U9 API, 환경 변수, 실행 방법

### 바꾸지 않음

- 루트 `README.md`, `.env.sample`, `.gitignore`, `.github/workflows/main.yml`
- 기존 서비스 운영 코드와 Flyway. U9는 Flyway 마이그레이션을 더하지 않으므로 V7은 쓰지 않습니다.
- 개발 스키마 `yeogi-v2`. 모든 시험은 격리 스키마만 씁니다.

## 주요 구현 결정

- **한 실행 = 한 트랜잭션, 사건마다 저장점**
  - 저장 범위 초과(DataError)와 제약 위반(IntegrityError)은 그 사건만 MALFORMED(UNEXPECTED_ERROR)로 둡니다. 한 실행에서 5건을 넘으면 실행을 멈춥니다.
  - 그 밖의 DB 오류는 실행 전체를 롤백합니다. 위치도 그대로라 다음 주기에 같은 결과로 다시 합니다(NFR7.33).
- **수집 잠금**: `settlement_lock` 행 `source_ingestion`을 `FOR UPDATE`로 잡습니다. `innodb_lock_wait_timeout`은 5초로 바꿨다가 잡은 즉시 되돌리고, 실패하면 연결을 버립니다. 관리자 처리도 같은 잠금을 쓰고, 5초를 넘으면 409 INGESTION_BUSY입니다(NFR7.29).
- **두 위치**: 읽은 위치(`scannedPosition`)는 빈틈이 있어도 계속 나아갑니다. 확정 위치(`committedPosition`)는 처리했거나 만료·해결된 순번까지만 나아갑니다(NFR7.30).
- **보류 재시도**: 여전히 보류 조건이면 행을 그대로 둡니다. 형식 오류·충돌이 되면 HELD 행을 닫고, 처음 보류 사유를 detail에 남긴 새 행을 만듭니다(BR3.4).
- **사건 상태값**: 상태 이력의 `previousStatus`·`newStatus`는 기존 `ReservationStatus` 값 세 개만 받습니다(BR2.3). 이 문제는 Step 6 시험이 찾았고, 처음 구현에서는 길이만 검사했었습니다.
- **관리자 요청의 날짜·시각**: 요청 본문은 엄격 모델입니다. `paidAt`·`checkOutDate`만 JSON 문자열(ISO-8601)을 받도록 `strict=False`입니다. 시간대 없는 시각은 그대로 거부합니다.
- **알 수 없는 필드**: 사건 본문의 알 수 없는 필드는 무시합니다(`extra="ignore"`, 계약의 앞으로 호환).

## 계획과 다른 점

- 생산자 시험 위치: 계획은 정산용 새 패키지였지만, `com.onerty.yeogi.customer.reservation`에 두었습니다. 같은 패키지의 `ReservationTestFixture`(고객 토큰으로 예약 API 호출, #63 이후 필요)를 다시 쓰기 위해서입니다. 시험 파일만 추가했고 운영 코드는 그대로입니다.
- 프로세스 그룹: macOS에는 `setsid`가 없습니다. 그래서 bash 작업 제어(`set -m`)로 생산자를 새 프로세스 그룹에서 띄우고, 정리할 때 그룹 전체를 끝냅니다. 같은 효과입니다.
- `quarantined_event` 기본 키: 같은 사건이 HELD → CONFLICT가 되면 행이 두 개 필요합니다. 그래서 대리 키(`id`)를 두고, OPEN일 때만 eventId가 유일하도록 생성 열 `open_event_id`에 유일 인덱스를 걸었습니다. entities.md의 "OPEN일 때만 유일"과 같은 의미입니다.
- 대사 성능 시험(NFR7.28): 정산 쪽 1만 건과 원천 거래 5천 건은 시험 준비로 SQL로 직접 넣었습니다. 수집 성능은 NFR7.25 시험이 따로 확인합니다.

## 끝단 간 워킹 스켈레톤 (NFR7.35, 단위 명령 3번)

`bash scripts/e2e/run-e2e.sh`(격리 값 `VERIFY_DB_NAME=yeogi_verify_u9`, `SPRING_DATA_REDIS_DATABASE=1`)

- 스키마: `yeogi_verify_u9_e2e`(Flyway), `yeogi_verify_u9_e2e_stl`(Alembic). 끝나면 지웁니다. 개발 스키마는 쓰지 않습니다.
- Spring 생산자 `SettlementE2eProducerTest`
  - 고객 토큰으로 예약 API를 호출해 예약 3건을 만듭니다.
  - 예약 R1은 트랜잭션 안에서 U2 기록 기능으로 `PaymentCompleted`를 남깁니다.
  - 상태 사건 하나는 롤백해 순번 빈틈을 만듭니다.
  - 늦은 커밋을 만듭니다. X(R2)는 순번을 먼저 받고 수집 1차가 끝난 뒤 커밋하고, Y(R3)가 먼저 커밋합니다.
- Python `tests/e2e/test_skeleton.py` 6건

| 시험 | 확인 내용 | 결과 |
|---|---|---|
| `test_first_run_creates_source_transaction_with_fixed_rate` | 원천 거래 1건, 결제 시각 수수료율 버전·basis points 고정 | 통과 |
| `test_first_run_stores_status_history_from_reservation_api` | 예약 API가 남긴 상태 이력 3건 | 통과 |
| `test_late_commit_is_pending_then_resolved` | 늦은 커밋 순번 PENDING → 다음 실행 RESOLVED | 통과 |
| `test_rolled_back_sequence_stays_a_gap_and_expires` | 롤백 순번 PENDING → 대기(e2e 2초) 뒤 EXPIRED, 확정 위치 진행 | 통과 |
| `test_rerun_changes_nothing` | 4번째 실행에서 변화 없음 | 통과 |
| `test_measured_first_seen_delay_is_recorded` | 사건 발생 → 처음 읽힘 지연 측정, 60초 미만 | 통과 |

출력(병합 뒤 최종 실행):

```
[e2e] runs=[(4, 7, 5), (4, 7, 1), (7, 7, 0), (7, 7, 0)] gaps={5: 'EXPIRED', 6: 'RESOLVED'} first_seen_ms=[381, 395, 401, 436, 542]
[e2e] first_seen_delay_ms max=542 all=[381, 395, 401, 436, 542]
6 passed in 16.66s
Spring 생산자: tests=1 skipped=0 failures=0 errors=0
Python 끝단 간: tests=6 skipped=0 failures=0 errors=0
끝단 간 검증 통과
```

`runs`는 실행마다 (확정 위치, 읽은 위치, 미해결 빈틈 수)입니다.

### 빈틈 대기·수집 주기 결정 (NFR7.27)

- 측정: 사건 발생에서 수집이 처음 읽기까지의 지연은 최대 601ms(병합 전), 542ms(병합 뒤)였습니다. 이 값에는 시험의 수집 호출 간격이 포함되므로, 기존 서비스 트랜잭션 시간의 상한으로 봅니다.
- 규칙은 max(10분, 측정 최대×10)입니다. 측정 최대×10은 약 6초이므로 **기본 빈틈 대기 10분(600초)을 유지**합니다.
- 수집 주기 기본 60초도 유지합니다. 500건 실행이 10초 목표보다 훨씬 짧아(아래 NFR7.25) 주기 안에 끝납니다.
- 끝단 간 시험만 빈틈 대기 2초를 씁니다(cicd-pipeline 2.1절).

## 요구사항별 테스트와 결과

공통 명령(격리 값): `VERIFY_DB_NAME=yeogi_verify_u9 BASELINE_PORT_OFFSET=10 BASELINE_REDIS_DB=1 SPRING_DATA_REDIS_DATABASE=1 ./scripts/verify.sh`. MySQL 8.4에서 실행했고, 마이그레이션 계정은 이번 검증 실행에만 root를 썼습니다. 시험 파일 경로는 `settlement-service/tests/` 기준입니다.

| 요구사항 | 테스트 | 결과 |
|---|---|---|
| FR13.1, FR22.1, BR4.1, BR4.3 | `db/source_ingestion/test_ingest.py::test_payment_completed_creates_source_transaction_with_fixed_rate`, `test_same_payment_from_another_event_is_duplicate_or_conflict`, 끝단 간 `test_first_run_creates_source_transaction_with_fixed_rate` | 통과 |
| BR4.2, NFR6.25 | `test_ingest.py::test_payment_without_effective_rate_is_conflict`, `test_admin_api.py::test_no_commission_rate_is_resolved_by_assigning_existing_version`(지정 없이 409, 없는 버전 400, 지정 뒤 `rate_assigned_by`·사유 기록) | 통과 |
| BR1.1~BR1.5, NFR7.30, NFR7.31 | `test_ingest.py`: `test_pending_gap_holds_committed_position_then_resolves`, `test_expired_gap_lets_position_pass_and_late_event_still_resolves`, `test_new_events_keep_flowing_while_position_waits_at_gap`(600건), 끝단 간 늦은 커밋·롤백 빈틈 | 통과 |
| BR1.6 | `test_admin_api.py::test_confirm_rollback_only_for_expired_gap`(PENDING 409, EXPIRED만 확인, 재확인 409, 없는 빈틈 404) | 통과 |
| BR2.1, BR2.2, NFR3.9 | `test_ingest.py::test_rerun_changes_nothing`, `test_unknown_event_type_is_ignored_and_position_moves`, 끝단 간 `test_rerun_changes_nothing` | 통과 |
| BR2.3, NFR6.23 | `test_source_ingestion_unit.py`: 정상·필수 누락·범위 초과(2^31, 2^63)·음수·문자열 숫자·시간대 없는 시각·날짜 형식·열거 오류·JSON 아님, detail에 입력값 없음, 알 수 없는 필드 무시, 스키마 이름 주입 입력 6종, 설정 범위 8종 | 통과 |
| BR3.1, BR3.5, NFR7.32 | `test_ingest.py::test_malformed_event_is_quarantined_and_others_continue`, `test_data_error_quarantines_only_that_event`, `test_too_many_unexpected_errors_abort_the_run`, `test_handlers.py::test_unsupported_schema_version_is_malformed` | 통과 |
| BR3.2, BR3.4 | `test_handlers.py::test_events_after_malformed_event_of_same_reservation_are_held`(상태 이력은 보류 아님), `test_refund_before_payment_is_held_then_applied`, `test_held_event_that_becomes_conflict_keeps_both_rows` | 통과 |
| BR3.3, NFR6.21 | `test_admin_api.py::test_exclude_quarantined_event_then_held_event_is_released`(수행자·두 번째 처리 409·보류 재처리), `test_retry_still_failing_is_409`, `test_reason_is_required` | 통과 |
| BR5.1~BR5.4, NFR2.1 | `test_handlers.py`: `test_refund_is_applied_once_per_refund_id`, `test_refund_for_backfill_without_payment_is_conflict`, `test_refund_reservation_mismatch_is_conflict`, `test_refund_before_operation_start_is_conflict`(경계 직전·직후), `test_cumulative_refund_may_equal_but_not_exceed_payment`(2^31−1) | 통과 |
| FR14.4, BR6.1, BR6.2 | `test_handlers.py::test_unpaid_expiry_is_recorded_without_source_transaction`, `test_expiry_of_paid_reservation_is_conflict`, 끝단 간 `test_first_run_stores_status_history_from_reservation_api` | 통과 |
| FR23.3, BR7.1~BR7.3 | `test_handlers.py`: CONFIRMED·결제 없음·일부 값·NEEDS_REVIEW·issues 없음·같은 재전송(중복)·다른 재전송(충돌) 6건 | 통과 |
| BR8.1, BR8.2, NFR6.25 | `test_admin_api.py::test_attribution_review_attribute_creates_admin_transaction`(필수 값 누락 400, 환불 > 결제 400, origin ADMIN·createdBy, 재처리 409), `test_attribution_with_existing_payment_is_409`, `test_attribution_exclude_turns_held_refund_into_conflict` | 통과 |
| BR9.1, BR9.2, NFR7.34, NFR7.38 | `test_reconciliation.py`: `test_reconciliation_groups_by_kst_date_and_counts_refunded_payment`(KST 23:59:59와 00:00이 다른 날짜, 환불된 결제 불일치 아님, 기간 매개변수), `test_missing_settlement_side_is_mismatch_and_unprocessed_is_counted`, `test_operation_start_excludes_earlier_source_rows`, `test_backfill_and_review_categories` | 통과 |
| BR10.1 | `test_reconciliation.py::test_queries_for_statement_side`(KST 월, 누적 환불, 위치 이후 환불) | 통과 |
| NFR6.20 | `test_admin_api.py::test_admin_only`(6경로 × 토큰 없음 401, HOST·CUSTOMER 403), `test_every_route_in_router_is_covered`, `test_ingestion_not_configured_is_503` | 통과 |
| NFR6.22 | `test_source_ingestion_unit.py::test_every_source_statement_is_lock_free_select`(문장 7개), `test_writes_and_locking_reads_are_not_read_only`, `test_schema_and_startup.py::test_guard_blocks_write_and_locking_read_on_source_schema`, 대사 뒤 기존 표 그대로(`test_reconciliation_groups_by_kst_date…`) | 통과 |
| NFR6.24, NFR7.36, NFR7.37 | `test_ingest.py::test_run_log_has_counts_and_no_payload_values`(INFO 실행 줄, WARN 주의 줄, 본문 값 없음), 격리 목록에 payload 없음(`test_exclude_quarantined…`) | 통과 |
| NFR7.25 | `test_ingest.py::test_five_hundred_events_within_ten_seconds` | 통과 |
| NFR7.26, NFR7.27 | 끝단 간 측정(최대 542ms), 위 "빈틈 대기·수집 주기 결정" | 측정·기록 |
| NFR7.28 | `test_reconciliation.py::test_ten_thousand_events_reconcile_within_five_seconds`(사건 1만·원천 거래 5천, 0.044초) | 통과 |
| NFR7.29 | `test_ingest.py::test_run_after_waiting_for_lock_sees_previous_run`, `test_lock_busy_skips_the_run`(4.5~10초 안에 건너뜀, 대기 설정 복원), `test_concurrent_runs_do_not_duplicate`, `test_admin_api.py::test_admin_action_while_ingestion_holds_lock_is_409`, `test_reconciliation.py::test_scheduler_skips_overlapping_tick_and_stops`, `test_scheduler_runs_in_one_process_without_overlap`, `test_schema_and_startup.py::test_app_lifespan_runs_ingestion_only_when_enabled` | 통과 |
| NFR7.33 | `test_ingest.py::test_programming_error_rolls_back_whole_run`, `test_reconciliation.py::test_wrong_source_schema_fails_run_then_next_run_recovers` | 통과 |
| NFR7.35 | 끝단 간 단계(위 절) | 통과 |
| NFR5.1 | `test_source_ingestion_unit.py::test_u9_code_has_no_delete_path`(패키지에 DELETE·TRUNCATE 없음, DELETE 경로 없음), `test_migrations.py`(파괴적 문장 없음) | 통과 |
| 스키마 | `test_schema_and_startup.py`(초기 행, 결제·예약·환불 유일, 음수·초과 환불·없는 수수료율 버전 거부, OPEN 격리 중복 거부), `test_schema.py::test_migrated_schema_matches_models` | 통과 |
| UTC 저장 | `test_ingest.py::test_occurred_at_is_utc` | 통과 |
| NFR8.9 | 기준선 키트(아래) | 회귀 0건 |

실행하지 않은 시험은 MySQL 8.0.41 호환성 확인입니다. 이 PC에는 8.0.41 컨테이너가 없어 8.4에서만 실행했습니다. 쓰는 구문(생성 열, 검사 제약, `WITH RECURSIVE`는 시험에서만)은 8.0.16 이상에서 동작합니다.

## 전체 실행 결과

| 명령 | 결과 |
|---|---|
| `./scripts/verify.sh`(위 격리 값, 단계 3 포함) | **종료 코드 0**. Java 빌드·테스트 통과, 변경 Java 줄 커버리지 검사 통과(Java 운영 코드 변경 없음). Python 300건 통과(e2e 6건 제외), 커버리지 95.22%(리뷰 반영 뒤 재실행). 끝단 간 단계 통과 |
| 기준선 키트(`BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`: reset → start-apps → run-scenarios → run-batch → stop-apps) | 33 PASS · 3 FAIL(PY2·PY3·PY4, U5 범위). `compare.sh` 직전 실행 대비 회귀 0건(RS5 신규 PASS). 문서 판정 대비 RS2·RS3 FAIL→PASS(U4), **회귀 0건** |

PR 전에 최신 `origin/feature-try-ai-dlc`를 병합했습니다. 충돌은 없었습니다. 이 병합에는 #72 V6, #63·#64·#68·#69가 들어 있습니다. 위 두 결과는 병합한 상태에서 실행한 것입니다.

## 알려진 한계(범위 밖)

- 결제 표 구조는 U5에서 바뀝니다. 대사의 원천 쪽 결제 질의는 U5가 함께 고칩니다(BR9.1 근거).
- 만료 시각은 별도 열이 없어 `reservation.updated_at`을 씁니다. U6이 만료 시각 열을 두면 그 열로 바꿉니다.
- 운영 계정의 SELECT 전용 권한은 DB 계정 권한 변경이라 하지 않았습니다(사람 승인 대상). 대신 실행 전 훅으로 기존 스키마 쓰기와 잠금 조회를 막습니다.
- 정산 서비스 인스턴스가 여럿이면 DB 잠금으로 한 번에 하나만 실행합니다. 같은 프로세스 안의 겹침은 실행 중 표시로 건너뜁니다.
- 코드 리뷰 1차는 READY였고, Minor 6건이 나왔습니다(`reviews/review-01.md`).
  - 고친 것(3건)
    - 보류 재시도에서 저장 오류(DataError·IntegrityError)가 나면 실행 전체가 멈췄습니다. 이제 그 사건만 MALFORMED(UNEXPECTED_ERROR)로 격리합니다(BR3.5).
    - 귀속 지정의 `paidAt`·`checkOutDate`가 2000-01-01~2099-12-31 밖이면 500이 아니라 400입니다.
    - 명령줄 `-m`이 `addopts`를 덮어써 끝단 간 시험이 잘못 모이던 문제를 고쳤습니다. 이제 `SETTLEMENT_E2E_DIR`이 없으면 오류 대신 건너뜀입니다. 검증 단계 3은 건너뜀 0건을 확인합니다.
  - 고치지 않고 남긴 것(3건)
    - 빈틈 행은 순번마다 하나씩 만들고 상한이 없습니다. 순번이 크게 뛰면 한 실행에서 행이 많이 생길 수 있습니다. 기존 서비스의 순번은 AUTO_INCREMENT라 롤백된 만큼만 빕니다. 만료 빈틈도 실행마다 다시 조회합니다. 운영 규모에서 문제가 되면 U10 이후에 다룹니다.
    - `commissionRateVersionId`는 NO_COMMISSION_RATE가 아닌 RETRY에도 적용됩니다. 지정한 버전과 수행자·사유가 원천 거래에 남으므로 추적할 수 있습니다.
    - `run-e2e.sh`는 실행 중인 pytest가 끝난 뒤에 TERM·INT 신호를 처리합니다. 정리는 늦게라도 반드시 실행됩니다.
