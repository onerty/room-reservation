## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-design/security-design.md > 2절 실수 방지, observability-design.md > `listed_not_reviewed` 로그 | 지정 예약(`cancel-uncertain-reservation-ids`)을 실행이 끝난 뒤에야 점검합니다. 잘못 적은 ID, 존재하지 않는 예약, 대상이 아닌 예약은 시작 전에 걸러지지 않고, 끝에 WARN 한 줄(`listed_not_reviewed`)로만 드러납니다. 그 시점에 이미 CONFIRMED 사건이 커밋되어 있고, 사건은 추가만 되는 표이며 U9에는 BACKFILL 거래를 고치는 경로가 없습니다(`resolve_attribution`은 OPEN 확인 건에만 동작). 금전 위험(U5 전 취소의 과다 정산)을 막으려고 둔 설정인데, 입력 실수가 그 위험을 조용히 되살립니다. 또 실행이 끝난 뒤 흔적 없는 취소를 새로 알게 됐을 때의 처리 방법이 어디에도 없습니다. | (1) 전제 확인 단계에서 지정 ID를 읽기 전용으로 점검합니다. 존재하지 않거나(예약 없음) 형식이 틀린 ID는 사건 없이 `refused reason=LISTED_ID_INVALID`로 막습니다. 이미 반영되었거나 결제 사건이 있는 ID는 재실행을 위해 허용하되 시작 로그에 건수를 남깁니다. (2) 운영 절차에 "실행 뒤 취소를 새로 알게 되면"의 처리(예: 정산 확정 전이면 U9 관리자 절차나 별도 보정 요청으로 처리한다는 것과 담당)를 한 줄 이상 적고, 없다면 그 사실을 한계로 명시합니다. (3) 위 거부 사유와 지정 동작의 시험을 NFR7.80/NFR7.89 쪽에 추가합니다. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-design/reliability-design.md > 5절 끝단 간 | 끝단 간 계획이 `scripts/e2e/run-e2e.sh`의 실제 구조와 맞물리지 않아 그대로는 구현할 수 없습니다. (a) 기존 스크립트는 pytest를 `-m e2e`로 `tests/e2e` 전체에 돌리고 결과 건수를 최소 9건으로 검사합니다(`check_junit`). 같은 방식으로 둘째 단계를 돌리면 기존 시험이 새 T 설정에서 다시 돌고, 새 시험을 가려낼 표식·디렉터리·건수 기준이 없습니다. (b) 생산자는 `yeogi-customer` 시험이 백그라운드로 돌며 파일(`SETTLEMENT_E2E_DIR`)로 pytest와 맞물리는 구조인데, yeogi-batch 시험이 JDBC로 데이터를 넣고 작업을 실행한 뒤 pytest가 이어받는 순서와 동기화(순차 실행, 종료 대기, 결과 검사, 정리)가 적혀 있지 않습니다. (c) 같은 스키마에는 기존 시험의 상태가 남아 있습니다(예: `test_rolled_back_sequence_stays_a_gap_and_expires`가 만든 만료 빈틈, 기존 결제·환불 거래). "격리 0건", "빈틈 수", "확인 대기 수"를 절대값으로 단언하면 실패하므로 실행 전후 차이로 단언해야 합니다. (d) 기존 시나리오의 결제가 "결제 사건 있음"이 되려면 T가 그 결제 시각보다 뒤이면서 지금 이하여야 하고, 정산 쪽 `SETTLEMENT_OPERATION_STARTED_AT`도 같은 값이어야 합니다. T를 어디서 정하고 두 쪽에 어떻게 넘기는지가 없습니다. (e) yeogi-batch 시험 컨텍스트에서는 U6 `ReservationExpireScheduler`(기본 켜짐)가 e2e 스키마에서 같이 돌 수 있습니다. | 5절에 다음을 적습니다. 둘째 단계의 시험 위치와 표식(예: 별도 `-m` 값 또는 디렉터리)과 JUnit 최소 건수 갱신, yeogi-batch 시험의 실행·종료 대기·결과 검사와 pytest의 순차 연결, 단언은 단계 시작 때 센 값과의 차이로 한다는 원칙, T를 한 번 정해 두 쪽에 같은 값으로 넘기는 방법(결제 시각 뒤, 지금 이하), 시험 컨텍스트에서 U6 스케줄러와 기동 러너를 끄는 설정. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-design/logical-components.md > `SettlementBackfillJobConfig`, observability-design.md > 단계 기록 | 단계 상태를 FAILED로 만드는 방법이 "단계 리스너"라는 말뿐입니다. 방향은 맞습니다. Spring Batch 5에서 `afterStep`은 최종 저장(`jobRepository.update`) 전에 호출되고, 단계가 COMPLETED가 아니면 작업도 멈추므로, `stepExecution.setStatus(BatchStatus.FAILED)`와 `ExitStatus.FAILED.addExitDescription("failedIds=…")` 반환으로 구현할 수 있습니다. 그러나 U6 선례(`ReservationExpireTasklet`)는 `ExitStatus.COMPLETED`에 설명만 붙여 BatchStatus가 COMPLETED로 남으므로 그대로 따라 하면 NFR7.92를 만족하지 못합니다. 리스너가 실패를 아는 경로(프로세스 건너뜀 수 또는 실행 컨텍스트)와 전제 확인 실패(BR1.1)가 예외로 FAILED가 된다는 점, Runner가 FAILED 결과를 로그로 남기고 앱을 죽이지 않는다는 점도 없습니다. | 세 가지를 한 줄씩 적습니다. (1) `afterStep`에서 `processSkipCount > 0`이면 `setStatus(FAILED)`와 FAILED 종료 상태를 반환, (2) 전제 확인 실패는 예외로 FAILED, (3) Runner는 결과 상태를 로그에 남기고 계속 동작. 시험은 BATCH_STEP_EXECUTION의 STATUS와 EXIT_CODE를 직접 확인합니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-design/reliability-design.md > 4절 U9 변경 | 대사 질의에 더하는 문장이 `FROM settlement_event e`로 스키마 접두사가 없습니다. 이 질의는 정산 서비스 연결에서 기존 스키마를 가리키므로 `{s}.` 접두사(백틱 처리된 기존 스키마)가 있어야 합니다. 없으면 정산 쪽 스키마에서 찾아 오류가 나거나, 기존 스키마 읽기 전용 점검(`install_source_guard`)이 이 문장을 기존 스키마 대상으로 인식하지 못합니다. 같은 이유로 대상 쪽 `payment`·`reservation`도 접두사가 필요하며, 기존 문장(`source_backfill_targets`)이 그 형식입니다. | 보강 문장을 `{s}.`settlement_event` e`로 고치고, 레지스트리 시험이 모든 문장에 접두사가 있는지 확인하게 합니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-design/traceability.json | 추적표가 NFR7.90~NFR7.93(관측 요구사항 4건)을 담지 않습니다. 설계는 observability-design에서 이를 다루는데 `upstream_ids`와 `coverage`에는 22건만 있어 요구사항 26건과 맞지 않습니다. 또 NFR 리뷰 1차의 R-04(1,000건 근거, 잠금 유지 시간)와 R-06(환불 합은 64비트 정수, 사건 금액 범위를 넘으면 AMOUNT_MISMATCH 시험)에 대한 응답이 설계 문서에 없습니다. performance-design은 "충분한 여유값"이라고만 하고, 대상 건수의 출처를 적지 않았습니다. | 추적표에 NFR7.90~NFR7.93을 observability-design 대상으로 추가합니다. R-04는 예상 대상 건수의 출처 또는 "미확인, 실행 전 조회문으로 확인"과 건별 잠금 유지 시간의 기대값을, R-06은 BR3.4의 64비트 합과 범위 초과 시험을 설계에 한 줄씩 적습니다. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-design/security-design.md > 2절, ../functional-design/rules.md > BR1.1, BR3.3 | 새 설정 두 개가 기능 규칙을 바꿉니다. 전제가 둘에서 셋이 되고(`CANCELS_NOT_REVIEWED`), CANCEL_UNCERTAIN의 발생 조건에 "지정 예약"이 더해집니다. 그러나 기능 규칙 BR1.1·BR3.3, 기능 명세 4절 표, NFR7.80의 문구는 그대로이고, 새 동작을 가리키는 요구사항 ID가 없습니다. 코드 생성 단계에서 규칙 문서와 설계가 서로 다른 말을 하게 됩니다. 기술적으로는 타당합니다(건별 판정이 순수 함수라 입력만 늘고, 지정 예약은 canceled·환불 금액만 null로 두어 U9 확인 흐름에 그대로 맞고, 관리자가 환불 금액을 정하거나 제외할 수 있습니다). | 설계에 "BR1.1·BR3.3을 이렇게 넓힌다"는 대응표를 두고, 코드 생성 계획에서 규칙·명세 문서를 같이 고치도록 항목을 적습니다. 새 설정 둘의 시험(거부, 지정, 지정과 다른 사유의 겹침, 재실행)을 NFR7.80/NFR7.81 검증에 이름으로 포함합니다. | New |
| R-07 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-design/scalability-design.md > 1절 잠금과 멱등 | "예약 행만 잠그고 다른 행은 잠그지 않는다"를 검증하는 시험이 없습니다. 이 주장은 U6과 같은 JPQL(`SELECT r FROM Reservation r WHERE r.id = :id`, `PESSIMISTIC_WRITE`)로 로드해야 성립하고(즉시 로딩 연관은 따로 읽음), 엔티티를 `find` 하거나 연관을 함께 가져오는 조회로 바꾸면 MySQL에서 결제·사용자·객실 유형 행까지 잠글 수 있습니다. | 건별 처리는 U6과 같은 JPQL 조회를 쓴다고 적고, 잠근 동안 다른 연결이 같은 결제 행을 `FOR UPDATE NOWAIT`으로 잡을 수 있는 시험을 하나 둡니다. | New |
| R-08 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-design/observability-design.md > 실행 뒤 확인 | NFR7.93의 조회문 내용이 설계에 없습니다. "그 결제가 초기 반영 거래이고 환불 기록의 취소 시각이 T 전이며 합산에 들어 있는지 조회문으로 대조"라고만 되어 있고, 대조에 쓸 조회(어느 표의 어느 열을 비교하는지)와 통과 기준(충돌 건수 ≤ `confirmedCanceled`, 사유는 REFUND_BEFORE_OPERATION_START뿐)이 없습니다. | README에 들어갈 조회문의 대상 표·열과 통과 기준을 한 문단으로 적고, 시험이 그 파일을 읽어 실행하는지 NFR7.89와 같은 방식으로 정합니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 검증 도구 | 이 단계 정의가 지정한 도구 없음. 직접 대조 | 아래 항목을 코드와 대조했습니다. 빌드와 DB는 건드리지 않았습니다. |

**기술 항목별 확인 결과**

- 잠금과 격리: U6 `ReservationExpiry`가 REQUIRES_NEW, READ COMMITTED, JPQL `PESSIMISTIC_WRITE`를 같은 방식으로 씁니다. `Reservation`의 연관(`user`, `roomType`, `payment`)은 즉시 로딩이지만 JPQL에서는 따로 읽으므로 예약 행만 잠깁니다(위 Minor의 시험이 필요). 잠근 뒤 읽는 `payment`·`payment_cancel`·사건 조회는 U5가 같은 예약 잠금을 먼저 잡으므로 일관됩니다. 적절합니다.
- 단계 FAILED: 위 Minor 참조. 방향은 구현 가능하고, U6 선례가 COMPLETED로 남는 점만 다릅니다.
- 시간대: `hibernate.jdbc.time_zone: UTC`, 연결 UTC(`BatchTimeZoneTest`), `PaymentService`의 JVM 시간대 `LocalDateTime` 규칙과 같은 방식입니다. 운영 시작 월은 U9 `reconciliation.py`의 KST 첫날 계산과 같습니다. 적절합니다.
- 순번 빈틈: `settlement_event`는 `sequence` AUTO_INCREMENT이고 `JdbcSettlementEventStore`가 INSERT 한 번뿐이라, 1~6단계 실패는 순번을 쓰지 않고 7단계 이후 실패만 빈틈을 남긴다는 주장이 맞습니다. U9의 빈틈 확인(`confirm_rollback`)도 있습니다. 적절합니다.
- 키셋: `r.id > :lastId ORDER BY r.id`, 건너뛰거나 실패해도 위치가 앞으로 가므로 막히지 않습니다. `payment.reservation_id`는 UNIQUE(V1)이고 `idx_settlement_event_aggregate`는 (aggregate_type, aggregate_id)라 사건 확인에 쓸 수 있습니다. 적절합니다.
- U9 변경: `transaction.origin != "EVENT"` 조건은 `handlers.py`의 `_payment_refunded`에 그대로 들어갈 수 있습니다. 환불 일별 대사는 양쪽 모두 T 이전을 제외하므로(`reconciliation._range`) 새 정책과 어긋나지 않습니다. 대사 보강 문장은 위 Minor의 접두사만 고치면 됩니다.
- 새 설정 두 개의 기술적 타당성: 타당하나(위 Minor) 지정 ID의 사전 점검이 없어 충분하지 않습니다(첫 Major).

### Summary

단계 FAILED, 잠금, 시간대, 순번 빈틈, 키셋, U9 변경은 코드와 맞게 구현할 수 있습니다. 다만 새 설정의 지정 ID를 실행 뒤에야 점검하고 실행 뒤 발견의 처리 방법이 없는 점, 끝단 간 계획이 기존 `run-e2e.sh`의 구조(표식, 건수 검사, 순서, 공유 스키마 상태, T 전달)를 다루지 않는 점이 Major 2건이며, 규칙상 READY를 막지는 않지만 코드 생성 계획 승인 전에 고치기를 권합니다.
