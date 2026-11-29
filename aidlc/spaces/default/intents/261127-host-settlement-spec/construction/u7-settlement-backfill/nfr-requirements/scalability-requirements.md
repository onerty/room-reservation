# U7 확장성·동시성 요구사항: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서: `construction/u7-settlement-backfill/functional-design/`(rules.md, functional-spec.md, reviews/review-01.md), `inception/requirements-analysis/requirements.md`(requirements, FR23, NFR1~NFR8), `inception/contract-design/contract-summary.md`(contract-summary 1.1~1.4절, C2, C3), `codekb/room-reservation-fork/technology-stack.md`(technology-stack)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR3.26 | 같은 대상에 두 실행이 겹쳐도 예약마다 사건은 한 건입니다 | 동시성 통합 시험(두 실행 동시 출발) | BR1.4, NFR3 |
| NFR3.27 | 고객 취소가 겹쳐도 정산 금액은 같습니다. 초기 반영이 먼저면 NEEDS_REVIEW, 취소가 먼저면 CONFIRMED(canceled=false, 환불 0)이고 두 경우 모두 사건은 한 건입니다 | 동시성 통합 시험: 순서를 고정한 두 경우. 금액은 끝단 간 시험 (c)와 CANCELED 경우 | BR3.5, Q3 A |
| NFR3.28 | 이미 끝난 실행을 다시 실행하면 사건이 늘지 않고, 중간에 실패한 건만 기록됩니다 | 통합 시험 | BR1.4, BR5.1 |
| NFR3.29 | 페이지 크기보다 대상이 많아도, 건너뛰거나 실패한 건이 앞에 있어도 끝까지 처리합니다 | 통합 시험: 페이지 크기를 작게 설정 | BR1.2 |
