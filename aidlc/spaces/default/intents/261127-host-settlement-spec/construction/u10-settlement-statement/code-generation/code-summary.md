# 코드 요약: U10 u10-settlement-statement

## 만든 것

정산 서비스(Python)에 정산서를 만들었습니다(Bolt B6).
- (숙소, 귀속 호스트, 월) 정산서의 월 초안 생성·갱신과 금액 계산(FR14~FR16, FR23.1)
  - 수수료는 정수 basis points로 버림합니다(FR15, NFR2).
- 확정과 부호 기반 상태 전이(FR17, FR19.1, FR19.4)
- 확정 후 환불 조정, 늦게 발견된 거래 조정(사람 결정 Q2), 이월 대기 조정과 조정만 있는 정산서(FR18, ADR-014)
- 지급·회수 완료 기록(FR19.2, FR19.5)
- 확정 전 대사 경고(Q1), 기한 초과 표시(Q3), 초기 반영 합산 환불 내역(Q4)
- 관리자 API 5개와 호스트 API 2개(C7·C8, FR20, FR22)
- U11용 `add_adjustment`·`get_statement_state`(C9)
- 정합성 점검(NFR4)과 주기 작업

정리하면 다음과 같습니다.
- 위치: `settlement-service/src/settlement/statement/`(새 패키지), Alembic `0003_settlement_statement`, `auth.py`의 `require_host`, `startup.py` 연결
- 기술: Python 3.14, FastAPI, SQLAlchemy 2(READ COMMITTED 세션, 행 잠금 + version), pydantic 2, Alembic. 새 의존성은 없습니다.
- 기존 서비스 코드, Flyway(V7 쓰지 않음), U9 코드, 사람의 파일은 바꾸지 않았습니다.

## 파일

### 새로 만듦

- `statement/`
  - `models.py`: 표 8개
  - `settings.py`: 환경 변수 2개 + 운영 시작 시각(U9와 공유)
  - `months.py`: KST 월·지급 예정일·끝난 달·기한 초과
  - `calculation.py`: 수수료·지급액·부호 → 상태, 정수만 씀
  - `aggregate.py`: 잠금 읽기, 생성, 초안 갱신, 최신 확인, 조정 붙이기, 직전 반영 지급액
  - `generation.py`: 월 초안 생성
  - `reflection.py`: 확정 후 반영
  - `warnings.py`: 대사 경고
  - `service.py`: 확정, 지급·회수 기록, U11 함수
  - `views.py`: 조회 본문
  - `consistency.py`: 점검 1~6, 재계산
  - `jobs_lock.py`: 전용 연결 작업 잠금
  - `jobs.py`: 주기 작업·스케줄러
  - `api.py`: 라우터
  - `__main__.py`: 명령줄
- `migrations/versions/0003_settlement_statement.py`
  - 만들기만 합니다.
  - 잠금 행 `statement_jobs`를 넣습니다.
  - downgrade는 역순으로 지웁니다.
- 시험: 아래 "요구사항별 테스트와 결과" 표에 있습니다.

### 바꿈

- `auth.py`: `require_host` 추가(typ가 HOST가 아니면 403)
- `startup.py`
  - 정산서 설정 읽기와 READ COMMITTED 세션 팩토리
  - 라우터 2개
  - 정산서 주기 작업(설정으로 켬)과 종료 대기
- `migrations/env.py`, `tests/db/test_schema.py`, `tests/test_migrations.py`: U10 모델과 0003 반영
- `tests/db/conftest.py`: 시험 정리 순서를 U10 표 → U9 표 → 수수료율 버전으로 둠. 잠금 행은 남김.
- `pyproject.toml`: 시험 표시 `allow_inconsistency` 등록
- `settlement-service/README.md`: U10 API, 환경 변수, 명령줄, 성능 전체 규모 실행

### 바꾸지 않음

- 루트 `README.md`, `.env.sample`, `.gitignore`, `.github/workflows/main.yml`, `scripts/verify.sh`
- U9 패키지 코드(표는 읽기만 함)

## 주요 구현 결정

- **READ COMMITTED + 첫 SQL 잠금 읽기**
  - 정산서를 바꾸는 세션은 `statement_session_factory`(같은 엔진, `isolation_level="READ COMMITTED"`)로 엽니다.
  - 판단 전에 `SELECT … FOR UPDATE` + `populate_existing`으로 정산서 행을 잠급니다. 반영 작업이 잠그기 전에 본 상태와 잠근 뒤 상태가 다르면 롤백하고 다시 판단합니다(최대 3회).
  - 지급 기록이 먼저 커밋되면, 기다리던 반영 작업은 PAID를 보고 다음 정산서로 이월합니다. 시험이 이것을 확인합니다.
- **한 트랜잭션 = 정산서 행 하나**: 원인 정산서가 처리 완료(끝 상태)이면 잠그지 않고, 붙일 정산서만 잠급니다. 교착 순환이 없습니다.
- **직전 반영 지급액**(리뷰 1차 Major 반영)
  - 반영 기록(`refund_reflection`)에 남은 누적 환불로 지급액을 다시 계산합니다.
  - 항목·늦은 거래 조정·환불 조정·이월 대기 조정은 모두 "그때까지 반영 기록된 환불"로 계산되므로, 이 값은 설계의 "가장 최근 recalculatedPayoutAmount"와 같습니다.
  - 그래서 이월 대기 중 연속 부분 환불도 −27,000, −18,000이 됩니다(시험).
- **초안 갱신은 지우지 않음**: 원천 거래·원천 환불은 추가만 되므로 새 항목 추가, 반영 기록 추가, 항목 재계산만 합니다. 바뀐 것이 없으면 version도 그대로입니다.
- **최신 확인(STATEMENT_STALE)**: 확정 요청 안에서 자동 갱신하지 않습니다. 관리자가 검토한 금액만 확정됩니다.
- **작업 잠금**: 전용 연결에서 `statement_jobs` 행을 잡고 작업이 끝날 때까지 엽니다. 묶음 커밋은 다른 세션이 하고, 묶음마다 잠금 연결이 살아 있는지 확인합니다.

## 계획과 다른 점

- 작업 잠금을 `jobs.py`에서 `jobs_lock.py`로 나눴습니다. `api.py`·`generation.py`·`reflection.py`가 잠금만 쓰므로, 순환 import를 피하려는 것입니다.
- `statement_generation_run`에 `attempts`(시도 횟수) 열을 더했습니다(entities.md에 없음). 같은 달 재시도 WARN 로그(observability-design `statement.generation_retry`)의 근거입니다.
- 직전 반영 지급액을 조정 표에서 최근 값을 찾는 대신 반영 기록으로 다시 계산합니다(위 결정). 값은 같습니다.
- 생성 API가 작업 잠금 연결을 잃으면 503 `STATEMENT_JOBS_UNAVAILABLE`입니다. functional-spec 2절 오류 표에 없던 코드를 더했습니다.
- U11 `add_adjustment`는 초안에 대한 호출을 `INVALID_STATUS`로 거부합니다(BR10.1의 "DRAFT이면 예외"를 구체화).
- 생성 질의 EXPLAIN 확인은 따로 하지 않았습니다. 전체 규모 측정(10만 건 90초, 목표 10분)으로 성능이 충분함을 확인했고, 추가 인덱스는 넣지 않았습니다.

## 성능 측정 (NFR1.4~NFR1.7)

로컬 MySQL 8.4, 정산 격리 스키마에서 실행했습니다.

| 측정 | 규모 | 결과 | 목표·상한 |
|---|---|---|---|
| 월 초안 생성 | **전체 규모**: 호스트 1,000명, 거래 10만 건(1만 건 환불) | **90.059초** | 10분 |
| 같은 달 재생성(변화 없음, version·항목 불변) | 전체 규모 | 19.353초 | 첫 생성 × 1.5 + 1초 = 136.1초 |
| 월 초안 생성 | 축소판: 호스트 100명, 1만 건(매 검증) | 8.1~9.9초 | 1분 |
| 확정 후 반영 | 미반영 환불 1,000건 | 5.3~7.2초 | 1분 |
| 관리자 상세 | 항목 1,000건 | 0.026초 | 1초(상한 10초) |
| 관리자 목록 | 정산서 1,000건(200건씩 5쪽) | 0.037초 | 1초(상한 10초) |

전체 규모 실행의 조건은 다음과 같습니다.
- 명령: `SETTLEMENT_PERF_FULL=1`, `tests/db/statement/test_performance.py -k generation`
- 커밋: `d52f4f3`
- 실행 시각: 2026-11-28T20:36Z(KST 11-29 05:36)

출력은 다음과 같습니다.

```
[perf] scale=full 월 초안 생성(호스트 1,000명, 거래 100,000건): 90.059s (목표 600.0s, 실패 상한 600.0s) 목표 충족
[perf] scale=full 같은 달 재생성(변화 없음): 19.353s (목표 136.1s, 실패 상한 136.1s) 목표 충족
```

## 요구사항별 테스트와 결과

공통 명령(격리 값): `VERIFY_DB_NAME=yeogi_verify_u10 BASELINE_PORT_OFFSET=10 BASELINE_REDIS_DB=1 VERIFY_REDIS_DB=1 ./scripts/verify.sh`. 시험 경로는 `settlement-service/tests/` 기준이고, `db/statement/`는 `ds/`로 줄여 적습니다. 모든 DB 시험은 끝에 정합성 점검(점검 1~6, 확정 정산서 재계산)이 비어 있는지 자동으로 확인합니다.

| 요구사항 | 테스트 | 결과 |
|---|---|---|
| FR15.1~FR15.3, NFR2.2 | `test_statement_unit.py::test_fr15_example_at_10_5_percent`, `test_boundaries`(0·1원, 0%·99.99%, 2^31−1, 부분 환불), `test_invalid_inputs_are_rejected`, `test_float_is_rejected`, `test_calculation_has_no_float_or_decimal`, `ds/test_generation.py::test_fr15_example_generates_expected_line_items`(합계 119,334) | 통과 |
| FR14.1, FR11.3 | `ds/test_generation.py::test_statements_are_per_accommodation_host_and_month`(소유 변경 숙소는 호스트별), `ds/test_api.py::test_host_sees_only_own_confirmed_statements` | 통과 |
| FR14.2, FR23.1 | `ds/test_generation.py::test_kst_month_boundary_by_check_out_date`, `test_operation_start_month_lower_bound`, `ds/test_api.py::test_invalid_input_is_400`(운영 시작 전 달·끝나지 않은 달) | 통과 |
| FR14.3 | `ds/test_generation.py::test_fr15_example…`(생성 전 전액 환불 0원 항목) | 통과 |
| FR14.5, FR16.2, NFR1.5 | `ds/test_generation.py::test_generating_twice_is_idempotent`(같은 예약 한 번, version 불변), `ds/test_reflection.py::test_new_group_in_completed_month_gets_a_draft`, `ds/test_performance.py::test_monthly_generation_time`(재생성 불변) | 통과 |
| FR16.1, BR3.1 | `ds/test_jobs.py::test_run_jobs_generates_every_pending_month_then_reflects`, `ds/test_api.py::test_admin_flow_generate_confirm_pay`(생성 요청) | 통과 |
| FR16.3, NFR7.41 | `ds/test_generation.py::test_failure_isolates_one_statement_and_month_stays_running`(RUNNING 재시도, attempts 2, WARN), `ds/test_payout_and_concurrency.py::test_reflection_failure_is_isolated` | 통과 |
| FR16.4 | `ds/test_generation.py::test_regeneration_picks_up_new_refund_and_transaction`, `ds/test_reflection.py::test_reflection_refreshes_drafts` | 통과 |
| FR17.1, BR4.2 | `ds/test_confirm.py::test_confirm_sets_status_by_sign`, `test_version_mismatch_and_not_draft_are_409`, `test_stale_draft_is_rejected_until_regenerated` | 통과 |
| FR17.2, FR17.3, NFR4.2 | 정합성 자동 점검의 `recompute_confirmed`(모든 DB 시험), 확정 후 변경이 조정으로만 들어감(`ds/test_reflection.py` 전체) | 통과 |
| FR17.4 | `test_statement_unit.py::test_payout_due_date_is_10th_of_next_month`, `ds/test_generation.py::test_fr15_example…`(2025-11-10) | 통과 |
| FR18.1, FR18.3 | `ds/test_reflection.py::test_refund_after_confirm_adjusts_same_unprocessed_statement`(−27,000, −18,000) | 통과 |
| FR18.2 | `ds/test_reflection.py::test_full_refund_after_paid_goes_to_next_month_as_carryover`(−90,000 CARRYOVER), `test_carryover_skips_processed_statements` | 통과 |
| FR18.4 | `ds/test_reflection.py::test_same_refund_twice_makes_one_adjustment` | 통과 |
| FR18.5 | `ds/test_confirm.py::test_adjustment_only_statement_can_be_confirmed`(11월 −90,000 하나, RECOVERY_PENDING) | 통과 |
| 리뷰 1차 Major(FD) | `ds/test_reflection.py::test_pending_carryover_and_consecutive_partial_refunds`(이월 대기 −27,000·−18,000) | 통과 |
| 사람 결정 Q2 | `ds/test_reflection.py::test_late_transaction_on_unprocessed_statement`(+13,500, 이후 환불 −4,500), `test_late_transaction_after_paid_is_carried_and_later_refund_uses_its_baseline` | 통과 |
| FR19.1 | `ds/test_reflection.py::test_fr19_1_sign_transitions`(→ NO_ACTION_REQUIRED → RECOVERY_PENDING, 이력) | 통과 |
| FR19.2, FR19.5 | `ds/test_payout_and_concurrency.py::test_paid_record_from_payout_pending`, `test_recovered_only_from_recovery_pending`, `test_draft_and_second_record_are_rejected`, `test_payout_first_then_refund_goes_to_next_statement` | 통과 |
| FR19.3, NFR6.28 | `ds/test_api.py::test_admin_flow_generate_confirm_pay`(이력 CREATED·CONFIRMED·PAID, 수행자), `ds/test_reflection.py::test_fr19_1_sign_transitions` | 통과 |
| FR19.4 | `ds/test_confirm.py::test_negative_total_is_confirmed_as_recovery_pending`(30,000 − 90,000 = −60,000) | 통과 |
| FR20.1~FR20.3, FR11.1, NFR6.27 | `ds/test_api.py::test_host_routes_require_host`, `test_host_sees_only_own_confirmed_statements`(초안·남의 것 404, 목록 분리) | 통과 |
| FR22.1, FR22.2, 사람 결정 Q4 | `ds/test_api.py::test_backfilled_refund_breakdown`(환불 합계 40,000, 합산 30,000 + 원천 환불 내역, 원천 거래·수수료율 버전), `test_admin_flow…`(수수료율 "10.50") | 통과 |
| FR21.3(U11 함수), BR10 | `ds/test_payout_and_concurrency.py::test_dispute_adjustment_for_u11`(초안 거부, 멱등, 처리 완료 거부, 상태 조회) | 통과 |
| 사람 결정 Q1, NFR7.39 | `ds/test_confirm.py::test_related_warning_requires_reason`, `test_quarantine_found_through_reservation_and_attribution_review`, `test_global_warnings_do_not_block`, `test_reconciliation_unavailable_is_503`, `ds/test_api.py::test_confirm_with_related_warning_needs_reason`(공백만 사유 400) | 통과 |
| 사람 결정 Q3 | `test_statement_unit.py::test_overdue_boundary_is_kst_midnight_of_due_date`, `ds/test_reflection.py::test_overdue_draft_warning`, `ds/test_api.py::test_overdue_filter` | 통과 |
| NFR6.26 | `ds/test_api.py::test_every_route_is_listed`, `test_admin_routes_require_admin`(5경로 × 401·403) | 통과 |
| NFR6.29 | `ds/test_api.py::test_invalid_input_is_400`(8종), `test_list_query_validation` | 통과 |
| NFR6.30, NFR7.42~NFR7.44 | `ds/test_generation.py::test_generation_log_line`, `ds/test_reflection.py::test_reflection_log_line`, `test_overdue_draft_warning`(금액 없음) | 통과 |
| NFR5.4 | `test_statement_unit.py::test_statement_package_has_no_delete_path`, `test_migrations.py`(파괴 문장 없음, 0003) | 통과 |
| NFR3.10, NFR3.12 | `ds/test_payout_and_concurrency.py::test_two_connections_generating_concurrently_do_not_duplicate`, `test_lock_held_elsewhere_is_busy`, `ds/test_jobs.py::test_run_jobs_skips_when_lock_is_busy`, `test_scheduler_skips_overlapping_tick_and_stops`, `ds/test_api.py::test_generate_while_jobs_locked_is_409` | 통과 |
| NFR3.11 | `ds/test_payout_and_concurrency.py::test_same_version_confirmed_twice_only_once`, `test_payout_first_then_refund_goes_to_next_statement` | 통과 |
| NFR3.13, NFR4.1, NFR4.3 | 정합성 자동 점검(모든 DB 시험), `ds/test_payout_and_concurrency.py::test_consistency_checks_catch_tampering`(합계·환불 합·표 사이 중복을 잡음) | 통과 |
| NFR7.40 | `ds/test_reflection.py::test_refunds_for_months_without_generation_are_left_alone`, 늦은 반영 시험들 | 통과 |
| NFR7.45 | `ds/test_api.py::test_admin_flow…`(관리자 상세: 이력, 지급 기록, 경고, 기한 초과) | 통과 |
| NFR1.4, NFR1.6, NFR1.7 | `ds/test_performance.py`(위 "성능 측정") | 통과 |
| 설정·실행 | `test_statement_unit.py::test_settings_defaults_and_values`, `test_invalid_settings`(6종), `ds/test_jobs.py::test_app_runs_statement_jobs_only_when_enabled`, `test_command_line_generate_and_reflect` | 통과 |
| 스키마 | `tests/db/test_schema.py::test_migrated_schema_matches_models`(0003 포함) | 통과 |
| NFR8.10 | 기준선 키트(아래) | 회귀 0건 |
| NFR8.11 | `verify-settlement.sh` 커버리지 하한 | 95.42%(U10 패키지 84~100%) |

U5·U6보다 먼저 만들어 실제 결제·환불·만료 사건으로는 아직 검증하지 않았습니다. 시험용 원천 거래·원천 환불로 검증했고, U5·U6 확인 때 다시 확인합니다(bolt-plan B6).

## 전체 실행 결과

| 명령 | 결과 |
|---|---|
| AI-DLC 단위 확인 검증(리뷰 반영 뒤, 같은 격리 값) | **종료 코드 0**. Python 411건 통과, 커버리지 95.45%, 끝단 간 단계 통과 |
| `./scripts/verify.sh`(위 격리 값, `VERIFY_REDIS_DB=1`) | **종료 코드 0**. Java 빌드·테스트 통과, 변경 Java 줄 커버리지 검사 통과(Java 변경 없음). Python 410건 통과(e2e 6건 제외), 커버리지 95.42%. 끝단 간 단계 통과(Spring 1건, Python 6건) |
| 기준선 키트(`BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`) | 33 PASS · 3 FAIL(PY2·PY3·PY4, U5 범위). `compare.sh` 직전 실행 대비 판정 변화 없음, **회귀 0건** |

Step 0에서 최신 `origin/feature-try-ai-dlc`를 병합했습니다. #51(PR #77, `VERIFY_REDIS_DB`)이 들어 있고, 충돌은 없었습니다.

## 알려진 한계(범위 밖)

- 이의 제기 API는 U11입니다. U10은 `add_adjustment`·`get_statement_state`와 시험만 만듭니다.
- 계약 문서(contract-summary C7) 반영은 Main의 문서 PR로 요청합니다. 추가된 것은 다음과 같고, 기준은 functional-spec 2절입니다.
  - 생성 경로 `POST /admin/statements/drafts`
  - `overrideReason`, `overdue`, `LATE_TRANSACTION`
  - 오류 코드 `STATEMENT_STALE`, `RECONCILIATION_WARNING`, `RECONCILIATION_UNAVAILABLE`, `STATEMENT_JOBS_BUSY`, `STATEMENT_JOBS_UNAVAILABLE`
- 대사 경고는 격리 사건의 본문(accommodationId·hostId)이나 예약 ID로 숙소를 판단합니다. 판단할 수 없으면 전역 경고라 확정을 막지 않습니다(사람 결정 Q1).
- MySQL 8.0.41 컨테이너가 없어 8.4에서만 실행했습니다.
- 코드 리뷰 1차는 READY였고, Minor 4건이 나왔습니다(`reviews/` 기록).
  - 고친 것(3건)
    - 명령줄 `generate --month`도 API와 같은 대상 월 검사(끝난 달, 운영 시작 월 이후)를 씁니다. 공용 함수는 `generation.check_target_month`이고, 위반하면 종료 코드 2입니다.
    - 호스트 상세의 조정 항목에서 `createdBy`(관리자 식별자)를 뺐습니다. 관리자 응답은 그대로입니다.
    - 정합성 점검에 거래별 불변식을 추가했습니다. "항목 지급액 + 환불·늦은 거래 조정 합(이월 대기 포함) = payout(결제, 반영된 누적 환불)"이고, 점검 이름은 `transaction_payout_mismatch`입니다. 모든 DB 시험 끝의 자동 점검과 반영 작업 끝에서 실행됩니다.
  - 남긴 것(1건): 확정과 관리자 상세 조회가 열린 격리 사건을 모두 읽고, 숙소 정보가 없는 사건은 사건마다 원천 거래를 조회합니다(N+1). 지금 규모에서는 측정상 문제가 없습니다. 열린 사건이 많아지면 예약 ID를 한 번에 조회하도록 바꿉니다.
