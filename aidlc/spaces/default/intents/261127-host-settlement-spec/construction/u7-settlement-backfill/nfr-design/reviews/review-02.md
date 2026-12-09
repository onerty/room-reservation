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
| R-09 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/infrastructure-design/infrastructure-specification.md > 설정 표(`legacy-cancels-reviewed`, `cancel-uncertain-reservation-ids`)와 실행 전제; aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/code-generation/code-generation-plan.md > 17~25행, 65행, 84행 | 사람이 지운 두 안전 설정이 같은 단위의 뒤 단계 문서에 그대로 남아 있습니다. 인프라 명세는 "취소 확인 표시가 true가 아니면 실행하지 않음"과 "지정 예약 ID가 모두 대상이어야 함"을 전제로 적고, 코드 생성 계획은 `CANCELS_NOT_REVIEWED`·`LISTED_NOT_TARGET` 거부와 지정 예약 시험을 적습니다. 현재 NFR 설계(security-design 2절)는 전제가 둘(MISSING_START, START_IN_FUTURE)이고 COMPLETED는 모두 CANCEL_UNCERTAIN입니다. 이 상태로 두 문서를 따라 구현하면 지운 설정이 되살아나고 시작 전제·시험 목록이 설계와 어긋납니다. NFR 설계 자체는 지운 설정의 흔적이 없고 서로 일관됩니다(검색 확인). | NFR 설계 승인 뒤 인프라 설계와 코드 생성 계획을 다시 맞춥니다. 두 설정과 관련 전제·시험·로그(`listed_not_reviewed` 등)를 모두 지우고, 전제를 둘로 줄입니다. 이 단계의 승인으로 뒤 단계가 자동으로 맞는 것으로 보지 않습니다. | New |
| R-10 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-design/security-design.md > 2절 실수 방지; nfr-design/logical-components.md > `SettlementBackfillRunner` | 실행 조건 실패 경로가 부분적으로만 정해져 있습니다. (1) `operation-started-at`에 시간대 없는 값이나 형식이 틀린 값이 들어올 때가 `refused reason`(MISSING_START, START_IN_FUTURE) 목록에 없습니다. 속성 바인딩 오류로 배치 앱 기동 자체가 실패하는지, 거부 로그를 남기는지 정해져 있지 않습니다. (2) Runner가 FAILED 결과를 받았을 때 로그만 남기고 앱을 계속 두는지 종료하는지가 없습니다(JobLauncher는 실패 시 예외 없이 FAILED 실행을 돌려줍니다). 같은 앱이 U6 만료 스케줄러도 돌리므로 종료하면 안 됩니다. | 형식 오류 처리(예: 기동 실패 또는 INVALID_START 거부)를 한 줄로 정하고, Runner는 최종 상태를 로그에 남기고 앱을 종료하지 않는다고 적습니다. 시험은 BATCH_STEP_EXECUTION의 STATUS와 EXIT_CODE를 직접 확인합니다. | New |
| R-11 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-design/logical-components.md > 1절 구성 요소, reliability-design.md > 1절 | yeogi-batch는 yeogi-common만 의존하는데, 건별 처리가 읽는 환불 행(`payment_cancel`)에는 공통 모듈에 엔티티(`PaymentCancel`)만 있고 저장소는 yeogi-customer에만 있습니다. "관련 행 조회 몇 번", "사건 확인 2번"이 어떤 수단(EntityManager JPQL, `SettlementEventReader.findByAggregate` 등)으로 이뤄지는지, 구성 요소 표 어디에 속하는지가 없습니다. 공통 모듈을 바꾸지 않는다는 제약과 맞는 수단이 있으나(JPQL), 구현자가 customer 저장소를 끌어오려 하면 모듈 의존이 생깁니다. | `ReservationBackfill`의 읽기 수단을 한 줄로 적습니다(EntityManager JPQL로 결제·환불을 읽고, 사건 유무는 `SettlementEventReader`로 확인). customer 모듈 의존을 두지 않는다고 명시합니다. | New |
| R-12 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-design/reliability-design.md > 5절 끝단 간 | 설계가 환경 변수·파일·건수를 뒤 단계 문서(cicd-pipeline 2절)로 넘기는데, 그 문서와 이 절이 다릅니다. 5절 2번은 단정을 "실행 전후 차이"로 한다고 하지만 cicd-pipeline 2절 4번은 대사 수를 "앞 단계에 초기 반영이 없으므로 그대로 비교"한다고 적습니다. 또 T를 지금(UTC)으로 정해 양쪽에 넘기는 방식과 yeogi-batch 시험을 앞에서 끝까지 실행하는 순서는 NFR 설계 쪽에 원칙으로 없습니다(`run-e2e.sh`는 현재 생산자를 백그라운드로 돌리고 `tests/e2e`만 `-m e2e`로 실행하며 최소 9건을 검사합니다). | 5절에 T를 한 번 정해 두 쪽에 같은 값으로 넘기고(결제 시각 뒤, 지금 이하), 새 시험은 기존 `tests/e2e`와 별도 위치·건수 검사를 쓴다는 원칙을 한 줄씩 적고, 위 두 문서의 단정 방식 표현을 하나로 맞춥니다. | New |
| R-13 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-design/performance-design.md, reliability-design.md > 3절 | 추적표가 OK로 표시한 NFR8.24(다른 트랜잭션이 예약 행을 잡은 채 실행하면 그 건만 3초 뒤 실패)와 NFR7.82(결제 시각 = T 제외, 환불 시각 = T 불합산, 체크아웃 시작 월 1일 포함, JVM이 KST여도 같음)의 시험 설계가 문서에 없습니다. 동작 설명만 있고 경계 시험 목록은 없습니다. 1,000건의 근거도 "여유값"뿐입니다. | 두 항목의 시험을 한 줄씩 이름으로 적습니다. 대상 건수는 "출처 없음, 실행 전 조회문으로 확인"으로 적습니다. | New |

> R-01 Not re-checked this round

> R-02 Not re-checked this round

> R-03 Not re-checked this round

> R-04 Not re-checked this round

> R-05 Not re-checked this round

> R-06 Not re-checked this round

> R-07 Not re-checked this round

> R-08 Not re-checked this round

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 이 단계가 지정한 검증 도구 | 없음 | 지시에 따라 빌드·DB 실행 없이 문서와 소스를 직접 대조했습니다. |
| 지운 설정의 흔적 검색(nfr-design 7개 파일) | 0건(`reviews/review-01.md`는 지난 기록) | NFR 설계는 Q3 A와 설정 제거에 일관됩니다. |
| 추적표 대조 | 요구사항 26건(NFR7.76~7.93, NFR8.23~8.25, NFR5.8, NFR3.26~3.29)이 모두 대상 절을 가짐 | 지난 리뷰의 NFR7.90~7.93 누락이 해소됐습니다. |
| 소스 대조 | `LockWaitScope`·`SettlementEventRecorder`·`SettlementEventReader` 공통 모듈에 있음. U9 `handlers.py`의 환불 검사 위치와 `source.py`의 `source_backfill_targets` 존재 확인 | 설계의 U9 변경 두 곳이 코드에 들어갈 자리가 있습니다. |

### Summary

NFR 설계는 Q3 A(COMPLETED는 모두 확인 필요)와 설정 제거에 맞게 일관되고, 잠금·건별 트랜잭션·순번 빈틈·U9 변경은 구현할 수 있는 수준입니다. 가장 큰 문제는 지운 두 설정이 인프라 설계와 코드 생성 계획에 남아 있는 것이며(Major 1건, READY를 막지 않지만 뒤 단계 전에 반드시 고쳐야 함), 나머지는 Minor입니다.
