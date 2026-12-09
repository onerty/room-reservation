# U7 확장성·동시성 설계: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서: `construction/u7-settlement-backfill/nfr-requirements/`(performance-requirements, security-requirements, scalability-requirements, reliability-requirements, observability-requirements, tech-stack-decisions, reviews/review-01.md), `construction/u7-settlement-backfill/functional-design/`(functional-spec, rules), `inception/contract-design/contract-summary.md`(contract-summary C2·C3, 1.1~1.4절), 기존 코드(`yeogi-batch`, `yeogi-common` settlement.outbox·reservation, `settlement-service` source_ingestion)

## 1. 잠금과 멱등 (NFR3.26, NFR3.28)

- 예약 행만 U6과 같은 JPQL(`SELECT r FROM Reservation r WHERE r.id = :id`)의 `PESSIMISTIC_WRITE`로 잠급니다. 다른 연결이 그 결제 행을 `FOR UPDATE NOWAIT`로 잡을 수 있는지 시험합니다. 다른 행을 잠그지 않아 U5·U6의 잠금 순서와 순환이 없습니다.
- 잠근 뒤 (RESERVATION, 예약 ID, SETTLEMENT_BACKFILLED) 사건이 있는지 봅니다. READ COMMITTED라서 앞 실행이 커밋한 사건이 보입니다.
- 둘째 실행은 같은 행에서 기다렸다가 '이미 반영'으로 건너뜁니다. 3초를 넘기면 그 건만 실패로 세고 다시 실행하면 정리됩니다.

## 2. 고객 취소와의 경합 (NFR3.27)

- U5 취소도 예약 행을 먼저 잠급니다. 취소 시각은 작업 시작 뒤이므로 T 이상입니다.
- 취소가 먼저면 (CANCELED, CANCELED)에 T 이후 환불만 있어 CONFIRMED(canceled=false, 합 0)입니다. 초기 반영이 먼저면 COMPLETED라 NEEDS_REVIEW입니다. 두 순서에서 사건이 한 건이고 본문이 이와 같은지 시험합니다.
- 앞의 경우는 환불 사건이 BACKFILL 거래에 반영되고, 뒤의 경우는 보류됐다가 관리자 지정(환불 0) 뒤 반영되어 금액이 같습니다(끝단 간 시험).

## 3. 키셋 (NFR3.29)

- `r.id > :lastId ORDER BY r.id`로 이어 읽습니다. 건너뛰거나 실패해도 위치가 앞으로 갑니다. 처리 상한은 두지 않습니다.
