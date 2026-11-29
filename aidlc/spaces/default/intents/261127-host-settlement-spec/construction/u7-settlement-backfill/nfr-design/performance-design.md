# U7 성능 설계: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서: `construction/u7-settlement-backfill/nfr-requirements/`(performance-requirements, security-requirements, scalability-requirements, reliability-requirements, observability-requirements, tech-stack-decisions, reviews/review-01.md), `construction/u7-settlement-backfill/functional-design/`(functional-spec, rules), `inception/contract-design/contract-summary.md`(contract-summary C2·C3, 1.1~1.4절), 기존 코드(`yeogi-batch`, `yeogi-common` settlement.outbox·reservation, `settlement-service` source_ingestion)

- **처리 비용(NFR8.23)**: 건당 잠금 읽기 1번, 관련 행 조회 몇 번, 사건 확인 2번, 환불 조회 1번, INSERT 1번입니다. 로컬에서 건당 수십 ms 이하를 예상합니다. 1,000건은 U6과 같은 시험 규모이고, 한 번만 실행하는 작업이라 사이드 프로젝트 데이터에 충분한 여유값입니다. `SettlementBackfillPerformanceTest`가 시간을 출력하고 600초를 넘으면 실패합니다.
- **잠금(NFR8.24)**: 예약 한 건만 짧게 잠급니다. 한 건이 예약 행을 쥐는 시간은 관련 조회 몇 번과 INSERT 한 번(수십 ms)이고, 트랜잭션 안에서 다른 잠금을 기다리지 않습니다. 고객 요청이 같은 예약에서 기다리는 시간은 한 건 처리 시간이고, 이 작업이 기다리는 시간은 3초로 끝납니다. 둘 이상의 예약을 한꺼번에 잠그지 않습니다.
- **조회**: 대상 조회는 `reservation.id` 순서로 읽고 `payment.reservation_id` UNIQUE 인덱스로 조인합니다. 사건 확인은 `idx_settlement_event_aggregate`를 씁니다. 인덱스를 더하지 않습니다.
