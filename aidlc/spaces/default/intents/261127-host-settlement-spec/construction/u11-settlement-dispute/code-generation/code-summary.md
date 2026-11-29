# 코드 요약: U11 u11-settlement-dispute

## 만든 것

이 단위는 정산 이의 제기를 만들었습니다(Bolt B8, 이슈 #10). 범위와 순서는 `inception/units-generation/unit-of-work.md`의 U11 항목과 `functional-design/functional-spec.md` 6절을 따랐습니다.

- **호스트 이의 제기**: `POST /api/v1/host/statements/{id}/disputes`(FR21.1, 계약 C8)
  - 자기에게 귀속된 정산서만 받고, 그중에서도 확정 후 아직 처리되지 않은 정산서만 받습니다. 남의 정산서·초안·없는 정산서는 404 `NOT_FOUND`입니다.
  - 409를 돌려주는 경우는 두 가지입니다.
    - `DISPUTE_NOT_ALLOWED`: 지급·회수가 끝난 정산서
    - `DISPUTE_ALREADY_OPEN`: 정산서에 열린 이의가 이미 있음
- **관리자 결정**: 목록은 `GET /api/v1/admin/disputes`, 승인·반려는 `POST /api/v1/admin/disputes/{id}/decision`입니다(FR21.2, 계약 C7).
  - 승인하면 같은 트랜잭션에서 U10 `add_adjustment`(C9)로 DISPUTE 조정을 붙입니다(FR21.3). 정산서 합계와 부호 상태는 U10이 다시 계산합니다.
  - 승인 시점에 지급·회수가 끝났으면 409 `STATEMENT_ALREADY_PROCESSED`입니다. 이때 이의는 SUBMITTED로 남고, 반려는 언제나 할 수 있습니다.
  - 이미 결정된 이의는 409 `DISPUTE_ALREADY_DECIDED`입니다.
- **이력**: 이의 제기와 결정마다 수행자와 시각을 남깁니다(FR21.4). 수행자는 호스트면 HOST·hostId, 관리자면 ADMIN·sub입니다.
- **정합성 점검**: 이의 정합성 점검 `check_disputes`는 시험 전용입니다(NFR4.4). U10 자동 점검과 반영 작업은 바꾸지 않았습니다.
- **위치와 기술**
  - 위치: settlement-service `settlement/dispute/`(models, service, consistency, api), Alembic `0004_settlement_dispute.py`
  - 기술: 기존 FastAPI, SQLAlchemy 2, Alembic, MySQL 8.4를 씁니다. 새 의존성·환경 변수, Flyway 변경, Spring 변경은 없습니다.

## 파일

### 새로 만듦

- `src/settlement/dispute/`: `__init__.py`, `models.py`, `service.py`, `consistency.py`, `api.py`
- `migrations/versions/0004_settlement_dispute.py`: 표 `settlement_dispute`, `dispute_status_history`
- 시험 `tests/db/statement/dispute/`
  - `__init__.py`, `conftest.py`
  - `test_dispute_flow.py`, `test_dispute_api.py`, `test_dispute_concurrency.py`
  - `test_dispute_failure.py`, `test_dispute_consistency.py`, `test_dispute_performance.py`, `test_dispute_source.py`

### 바꿈

- `src/settlement/startup.py`: 라우터 두 개를 `include_router`했습니다.
- `migrations/env.py`, `tests/db/test_schema.py`: U11 모델을 메타데이터에 등록했습니다. 그래서 마이그레이션 대 모델 비교에 U11 표도 들어갑니다.
- `tests/test_migrations.py`: 리비전 목록에 0004를 넣었습니다.
- `tests/db/conftest.py`: `_U10_TABLES` 맨 앞에 `dispute_status_history`, `settlement_dispute`를 넣었습니다. 이 표들이 정산서와 조정을 외래 키로 참조하므로 먼저 지워야 합니다.
- `settlement-service/README.md`: API 절에 U11 경로 세 개와 오류 코드를 더했습니다.

### 바꾸지 않음

- U10 `statement/` 패키지 전체: `add_adjustment`, 자동 점검, 반영 작업
- Spring 서비스, Flyway, `scripts/verify.sh`, 환경 변수
- 사람의 파일(루트 README, `.env.sample` 등)

## 주요 구현 결정

- **잠금 순서**: 결정은 이의 행을 먼저 잠그고, 승인이면 U10이 정산서 행을 잠급니다. 이의 제기와 지급 기록은 정산서 행만 잠그므로 순환이 없습니다(BR3.1).
  - 동시성 시험에서 교착(1213)과 500은 없었습니다.
  - 승인이 잠금을 쥔 동안 새 이의 제기는 정산서 잠금을 기다리고, 승인 뒤에 접수됩니다.
- **세션**: API는 U10 정산서 세션 팩토리(`app.state.statement_session_factory`, READ COMMITTED)와 `session.begin()`을 씁니다.
  - 그래서 두 번째 이의 제기는 정산서 잠금을 기다린 뒤 커밋된 첫 이의를 보고 409가 됩니다.
  - 성공 로그는 블록을 나온 뒤(커밋 뒤)에 남깁니다.
- **오류 형식**: `DisputeRefused`가 U10 `StatementError`를 이어받아 응답 형식을 맞춥니다. 여기에 로그 분류(`log_reason`)만 더합니다. `add_adjustment`의 `StatementAlreadyProcessed`는 같은 코드로 바꾸고, 다른 U10 오류는 그대로 돌려줍니다.
- **입력 검사**
  - 본문 모델은 `extra="forbid"`와 `strict=True`이고, 금액은 `StrictInt`입니다. 그래서 `10.0`, `"10"`, `true`도 400입니다.
  - 공백 확인은 검증에만 쓰고 원문을 그대로 저장합니다.
  - `adjustmentAmount: null`은 없는 값과 같게 봅니다. 승인에서는 400이고, 반려에서는 받습니다.
- **결정 필드 조합**: DB CHECK `ck_dispute_decision_fields`와 점검 함수의 규칙 (4)가 같습니다. CHECK가 있으면 점검 (4)는 평소 위반을 볼 일이 없습니다.
  - 그래서 시험 하나에서만 CHECK를 잠시 `NOT ENFORCED`로 바꿔 점검이 잡는지 확인합니다.
  - 그 시험은 끝나면 이의 행을 지우고 CHECK를 다시 켭니다.
- **경로 ID**: `1 ≤ id ≤ 2^63−1`로 제한했습니다. 넘으면 DB 오류 대신 400입니다.

## 계획과 다른 점

- `test_dispute_source.py`는 DB 데이터를 쓰지 않습니다. 다만 `tests/db/` 아래에 있어서 폴더 공통 픽스처가 DB에 접속합니다. 계획의 "DB 없음"은 "DB 데이터 없음"으로 읽어 주세요.
- 실패 주입은 승인뿐 아니라 반려와 이의 제기에도 넣었습니다(시험 3건).
- 그 밖에는 계획과 같습니다.

## 요구사항별 테스트와 결과

공통 명령(격리 값): `VERIFY_DB_NAME=yeogi_verify_u11 BASELINE_PORT_OFFSET=10 VERIFY_REDIS_DB=1 ./scripts/verify.sh`. 시험은 `tests/db/statement/dispute/` 기준입니다.

| 요구사항 | 테스트 | 결과 |
|---|---|---|
| FR21.1, BR1.1, NFR6.31 | `test_dispute_api.py::test_roles`(401·403), `::test_submit_responses`(다른 호스트·초안·없는 ID 404, 이의 0건), `test_dispute_flow.py::test_submit_refusals` | 통과 |
| BR1.2, BR1.4 | `test_dispute_flow.py::test_submit_refusals`(열린 이의 409, 결정 뒤 재제기, 지급 뒤 409 `DISPUTE_NOT_ALLOWED`) | 통과 |
| BR1.3, BR2.1, BR2.2, NFR6.33 | `test_dispute_api.py::test_submit_input_is_validated`(6건), `::test_submit_accepts_2000_characters`, `::test_decision_input_is_validated`(16건), `::test_decision_amount_bounds_are_accepted`(±2^31−1, 사유 500자) | 통과 |
| BR1.5, FR21.4, NFR6.35 | `test_dispute_flow.py::test_submit_creates_dispute_and_history`(원문 저장, 이력), `test_dispute_api.py::test_decision_responses`(이력 수행자 HOST·21, ADMIN·admin-7) | 통과 |
| FR21.2, BR2.3, BR2.6 | `test_dispute_flow.py::test_reject_leaves_statement_unchanged`, `::test_decided_dispute_cannot_be_decided_again`, `test_dispute_api.py::test_decision_responses` | 통과 |
| FR21.3, BR2.4, NFR7.73 | `test_dispute_flow.py::test_positive_approval_raises_total_and_keeps_line_items`(합계 90,000→97,000, version +1, 원인 키, 항목 불변), `::test_negative_approval_moves_to_recovery_pending`(−10,000, 상태 이력 ADJUSTED) | 통과 |
| BR2.5 | `test_dispute_flow.py::test_approval_after_payout_is_refused_and_reject_still_works`, `test_dispute_api.py::test_decision_responses` | 통과 |
| NFR3.23 | `test_dispute_concurrency.py::test_two_decisions_on_one_dispute`[approve·reject](나중 요청 409, 조정 1건) | 통과 |
| NFR3.24 | `test_dispute_concurrency.py::test_payout_first_then_approval_is_refused`, `::test_approval_first_then_payout_with_old_version_conflicts` | 통과 |
| NFR3.25, BR3.1 | `test_dispute_concurrency.py::test_two_submissions_at_once`(201 1건·409 1건, 교착 없음), `::test_submission_waits_for_approval_on_same_statement` | 통과 |
| NFR7.72 | `test_dispute_failure.py::test_history_failure_rolls_back_everything`[승인·반려], `::test_submit_history_failure_leaves_no_dispute` | 통과 |
| NFR4.4, BR3.2 | `test_dispute_consistency.py`(정상 흐름 빈 결과 + 위반 네 종류: 금액 다름·조정 0건, 반려 이의의 조정, 열린 이의 2건, 필드 조합), conftest 자동 `check_disputes` | 통과 |
| NFR5.7 | `test_dispute_source.py`(패키지에 DELETE·TRUNCATE 없음, DELETE 경로 없음, 검사기 음성 대조), `tests/test_migrations.py`(0004 upgrade에 파괴 구문 없음), `test_dispute_consistency.py::test_check_constraint_rejects_bad_decision_fields`(3819) | 통과 |
| BR4.1 | `test_dispute_flow.py::test_list_filters_and_orders`, `test_dispute_api.py::test_list_filters_and_pages`(필터·쪽·잘못된 쿼리 400) | 통과 |
| NFR6.32 | `test_dispute_api.py::test_roles`(관리자 두 경로 × HOST·CUSTOMER 403, 토큰 없음 401) | 통과 |
| NFR6.34, 관측 NFR7.74·NFR7.75 | `test_dispute_api.py::test_log_lines_carry_ids_only`(다섯 종류 줄 형식, 내용·사유·금액 없음) | 통과 |
| NFR1.8 | `test_dispute_performance.py`: 이의 제기 **0.018s**, 승인 **0.010s**(항목 1,000건 정산서), 목록 **0.009s**(1,000건 중 200건). 목표 1초, 상한 10초 | 통과 |
| NFR8.22 | 기존 U10 시험 전체 통과(아래 단계 2 Python), 기준선 키트(아래) | 아래 참고 |
| NFR1.6, NFR6.26, NFR6.27, NFR6.30 | U10 요구사항(U11 문서에 같은 기준이라는 참조로만 있음) | 해당 없음 |

## 전체 실행 결과

| 명령 | 결과 |
|---|---|
| `./scripts/verify.sh`(위 격리 값) | **종료 코드 0** |
| 단계 1 | 마이그레이션 검사 통과, Fresh·기존 DB 경로 스키마 동등(Flyway 변경 없음) |
| 단계 2 Java | 통과. Java 변경이 없어 변경 줄 커버리지 대상 없음 |
| 단계 2 Python | **470건 통과**(U11 58건 포함, 기존 U8~U10 시험 전부 통과), 커버리지 **95.79%**. `dispute` 패키지는 api·models·service 100%, consistency 98%(상태 CHECK로 닿지 않는 분기 한 줄) |
| 단계 3 끝단 간 | 통과(Python 9건) |
| 기준선 키트(`BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`) | **37 PASS · 0 FAIL**, BA1·BA2 PASS. `compare.sh`: 개선 0건, 회귀 0건 |

- Step 0에서 최신 `origin/feature-try-ai-dlc`를 병합했고 충돌은 없었습니다.
- 기준선 판정 변화가 없으므로 README 반영 요청도 없습니다.

## 알려진 한계(범위 밖)

- 호스트가 자기 이의의 결과(특히 반려 사유)를 보는 API는 계약 C8에 없습니다(functional-spec 1절). 승인 결과는 정산서 상세의 조정으로 보입니다.
- 계약 C7·C8에 더한 항목은 Main에 계약 문서 반영을 요청합니다.
  - 409 사유: `DISPUTE_ALREADY_OPEN`, `DISPUTE_ALREADY_DECIDED`, `DISPUTE_NOT_ALLOWED`, `STATEMENT_ALREADY_PROCESSED`
  - 목록 필터: `status`, `statementId`, `limit`, `offset`
- 이의 목록 응답에는 이의 내용이 들어 있습니다. 관리자 전용 경로이고 BR4.1이 정한 항목입니다.

## 코드 리뷰

1차 판정은 READY입니다. Critical·Major는 0건, Minor는 5건이고 원문은 `reviews/review-01.md`에 있습니다.

- 고친 것(U11 시험 58건 다시 통과, `dispute` 커버리지 그대로)
  - (Minor 1) 점검 (2)가 이의 행 없는 DISPUTE 조정을 보지 않는 이유를 `consistency.py` docstring에 적었습니다. NFR4.4 (2)가 BR3.2를 그렇게 좁혔고, U10 시험이 이의 없이 DISPUTE 조정을 만들기 때문입니다.
  - (Minor 2) 원인 ID를 정수로 바꾸기 전에 ASCII 숫자인지 확인합니다. `'²'` 같은 유니코드 숫자에서 ValueError가 나지 않습니다.
- 남긴 것(근거)
  - (Minor 3) 추적의 BR1.5·BR2.4·BR3.2·BR4.1은 소스 파일을 가리킵니다. 각 규칙을 확인하는 시험은 위 "요구사항별 테스트와 결과" 표에 있습니다.
  - (Minor 4) `test_dispute_source.py`의 DB 접속은 "계획과 다른 점"에 적은 대로입니다.
  - (Minor 5) 동시성 시험의 `done.wait(1.0)`은 기다리는지만 봅니다. 순서는 결과 코드(409 사유)로 확인합니다. U10 동시성 시험과 같은 방식입니다.
