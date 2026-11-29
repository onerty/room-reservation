# U7 논리 구성: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서: `construction/u7-settlement-backfill/nfr-requirements/`(performance-requirements, security-requirements, scalability-requirements, reliability-requirements, observability-requirements, tech-stack-decisions, reviews/review-01.md), `construction/u7-settlement-backfill/functional-design/`(functional-spec, rules), `inception/contract-design/contract-summary.md`(contract-summary C2·C3, 1.1~1.4절), 기존 코드(`yeogi-batch`, `yeogi-common` settlement.outbox·reservation, `settlement-service` source_ingestion)

## 1. 구성 요소

| 구성 요소 | 위치 | 책임 | 근거 |
|---|---|---|---|
| `SettlementBackfillProperties` | yeogi-batch `backfill` | `yeogi.batch.settlement-backfill.*`: `enabled`(false), `operation-started-at`(시간대 있는 ISO 8601, 기본값 없음), `page-size`(200) | BR1.1 |
| `BackfillTargetQuery` | yeogi-batch `backfill` | 예약 ID 키셋 조회(잠금·사건 조건 없음) | BR1.2, NFR3.29 |
| `BackfillRestorer` | yeogi-batch `backfill` | 순수 판정. 값 묶음 → 사건 본문과 사유·귀속 출처. DB를 모릅니다 | BR2, BR3, BR4.2, NFR7.81 |
| `SettlementBackfilledPayload` | yeogi-batch `backfill` | 계약 C2 본문 | NFR7.79 |
| `ReservationBackfill` | yeogi-batch `backfill` | 예약 한 건(`backfillOne`). 새 트랜잭션, 잠금 대기 3초, 잠근 뒤 재확인, 판정, 사건 기록. 결과는 `BackfillOutcome` | BR1.3, BR1.4, BR4.1 |
| `SettlementBackfillTasklet` | yeogi-batch `backfill` | 전제 확인, 페이지 반복, 건별 예외 격리, 요약 | BR1.1, BR5 |
| `SettlementBackfillJobConfig` | yeogi-batch `backfill` | 작업 `SettlementBackfillJob`, 단계 `settlementBackfillStep`(리소스 없는 트랜잭션 관리자), 실패가 있으면 단계를 FAILED로 바꾸는 단계 리스너 | BR5.2 |
| `SettlementBackfillRunner` | yeogi-batch `backfill` | `enabled=true`일 때만 생기는 빈. `ApplicationReadyEvent`에서 작업을 한 번 실행 | NFR7.77 |
| U9 `source.py` `source_backfill_targets` | settlement-service | 결제 완료 사건 없음 조건 추가 | BR6.1 |
| U9 `handlers.py` `_payment_refunded` | settlement-service | T 전 환불 검사를 origin이 EVENT가 아닐 때만 적용 | BR6.2 |
| 운영 절차 | `yeogi-batch/README.md`(새 파일) | 실행, 실행 직후 확인, 관리자 지정 절차와 확인용 조회문, 끄기 | NFR7.93 |

## 2. 의존 방향

- Runner → JobLauncher → Tasklet → TargetQuery, ReservationBackfill → Restorer, `LockWaitScope`, `SettlementEventRecorder`, `Clock`
- yeogi-common은 바꾸지 않습니다. 작업이 yeogi-batch에만 있고, 끝단 간 시험도 yeogi-batch 시험으로 실제 작업을 실행합니다.
