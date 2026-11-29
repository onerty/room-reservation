# U7 관측 설계: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서: `construction/u7-settlement-backfill/nfr-requirements/`(performance-requirements, security-requirements, scalability-requirements, reliability-requirements, observability-requirements, tech-stack-decisions, reviews/review-01.md), `construction/u7-settlement-backfill/functional-design/`(functional-spec, rules), `inception/contract-design/contract-summary.md`(contract-summary C2·C3, 1.1~1.4절), 기존 코드(`yeogi-batch`, `yeogi-common` settlement.outbox·reservation, `settlement-service` source_ingestion)

| 로그(로거 `settlement.backfill`) | 수준 | 언제 | 근거 |
|---|---|---|---|
| `settlement.backfill result=start operationStartedAt=<UTC> operationMonth=<yyyy-MM>` | INFO | 시작 | NFR7.90 |
| `settlement.backfill result=refused reason=<MISSING_START\|START_IN_FUTURE>` | ERROR | 전제 확인 실패 | NFR7.80 |
| `settlement.backfill result=failed reservationId=… error=<분류>` | WARN | 건별 실패 | NFR7.92 |
| `settlement.backfill result=run read=… confirmedSnapshot=… confirmedRestored=… confirmedCanceled=… reviewSnapshot=… reviewRestored=… reviewUnattributed=… missingHostLink=… statusMismatch=… cancelUncertain=… amountMismatch=… already=… paymentEvent=… notTarget=… failed=… elapsedMs=…` | INFO | 끝 | NFR7.91 |

- read = confirmedSnapshot + confirmedRestored + reviewSnapshot + reviewRestored + reviewUnattributed + already + paymentEvent + notTarget + failed. confirmedCanceled은 확정 중 T 전 취소 수이고, 사유별 수는 한 건이 여러 사유면 겹쳐 셉니다.
- 건별 INFO는 남기지 않습니다. 확정·확인 필요 예약 목록은 아웃박스 사건으로 조회합니다(절차에 조회문).
- 단계 기록: READ_COUNT=읽음, WRITE_COUNT=기록한 사건, FILTER_COUNT=건너뜀(already·paymentEvent·notTarget), PROCESS_SKIP_COUNT=실패. 실패가 있으면 단계 리스너 `afterStep`이 `setStatus(BatchStatus.FAILED)`와 ExitStatus.FAILED를 정해 단계·작업 상태가 FAILED이고, EXIT_MESSAGE에 `failedIds=…`(U6과 같은 길이 제한)
- 실행 뒤 확인(NFR7.93): T 전 환불의 `REFUND_BEFORE_OPERATION_START` 격리는 그 결제가 초기 반영 거래이고 환불 기록의 취소 시각이 T 전이며 합산(`backfilled_refund_amount`)에 들어 있는지 조회문으로 대조한 뒤 반영 제외로 닫습니다. 대조가 안 맞으면 닫지 않습니다.
- 한 번 실행하는 작업이라 경보와 지속 지표는 두지 않습니다. 실행 직후 확인 절차(reliability-design 6절)가 감시를 대신합니다.
