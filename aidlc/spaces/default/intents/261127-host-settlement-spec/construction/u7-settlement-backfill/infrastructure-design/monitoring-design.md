# U7 모니터링 설계: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서: `construction/u7-settlement-backfill/nfr-design/`(performance-design, security-design, scalability-design, reliability-design, observability-design, logical-components, reviews/review-01.md), `functional-design/functional-spec.md`(functional-spec), `inception/domain-design/components.md`(components, SettlementBackfill), `inception/contract-design/contract-summary.md`(contract-summary), `scripts/verify.sh`, `scripts/e2e/run-e2e.sh`

## Metrics

| 지표 | 원천 | 정상 |
|---|---|---|
| 작업 상태 | `BATCH_JOB_EXECUTION`(`SettlementBackfillJob`) | COMPLETED |
| 실패 예약 | 단계 EXIT_MESSAGE, WARN `result=failed` | 0건. 있으면 다시 실행 |
| 확정·확인 필요·제외 수 | INFO `result=run` | 대사와 일치. COMPLETED는 모두 확인 필요이므로 확정은 취소가 기록된 건뿐 |
| 대사 초기 반영 | 정산 서비스 대사 API | source = settlement |
| 확인 대기 | 대사 needsReview | 관리자 처리에 따라 줄어듦 |
| 보류 환불 | 격리 목록 HELD(PAYMENT_NOT_INGESTED) | 확인 필요가 OPEN인 건의 T 이후 환불. 지정하면 풀림 |
| T 전 환불 충돌 | 격리 목록 REFUND_BEFORE_OPERATION_START | `confirmedCanceled` 이하. 아래 대조 뒤 반영 제외 |
| 순번 빈틈 | 대사 unprocessed의 pendingGaps·expiredGaps | 실행 전후 차이 0(기록·커밋 실패가 있었다면 그 수) |

## SLIs

- 한 번 실행하는 작업이라 시간 구간 목표(SLO)는 두지 않습니다. 성공 기준은 FAILED 0건과 대사 일치입니다.

## 실행 직후 확인 (감시를 대신함)

- 실행한 관리자가 바로 확인합니다: 작업 상태, 시작 로그의 T와 정산 서비스 설정 비교, 요약 로그의 합계, 다음 수집 뒤 대사 초기 반영 일치, 빈틈 수. 하나라도 어긋나면 다음 절차(관리자 지정)로 넘어가지 않습니다. 절차는 `yeogi-batch/README.md`에 둡니다.

## 실행 뒤 대조 (NFR7.93)

- 격리된 환불의 예약마다 정산 DB의 `source_transaction`(origin BACKFILL 또는 ADMIN, `backfilled_refund_amount`)과 원천 DB의 `payment_cancel`(canceled_at < T)의 `refund_amount` 합을 비교합니다. 같으면 반영 제외로 닫고, 다르면 닫지 않고 사람이 확인합니다. 조회문은 README에 둡니다.

## 로그 제한 (NFR7.78)

- observability-design의 항목만 남기고 금액·회원·예외 메시지는 남기지 않습니다.
