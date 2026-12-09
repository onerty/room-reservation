# U7 성능 요구사항: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서: `construction/u7-settlement-backfill/functional-design/`(rules.md, functional-spec.md, reviews/review-01.md), `inception/requirements-analysis/requirements.md`(requirements, FR23, NFR1~NFR8), `inception/contract-design/contract-summary.md`(contract-summary 1.1~1.4절, C2, C3), `codekb/room-reservation-fork/technology-stack.md`(technology-stack)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR8.23 | 대상 1,000건 한 번의 실행은 로컬에서 60초 안에 끝납니다. 실패 조건은 10배(600초)입니다 | yeogi-batch 통합 시험에서 시간을 재서 출력 | BR1.2, BR1.3 |
| NFR8.24 | 잠긴 예약 하나가 실행 전체를 막지 않습니다. 그 건의 대기는 3초로 끝나고 나머지는 같은 실행에서 기록됩니다 | 통합 시험: 다른 트랜잭션이 예약 행을 잡은 채 실행 | BR1.3, BR5.1 |

- 1,000건은 U6과 같은 시험 규모입니다(운영 데이터 규모 자료가 없어 여유값으로 둠). 예약 행은 한 건 처리 시간만 잠깁니다.
- 실행은 한 번이고 사용자 요청 경로가 아니므로 응답 시간 목표는 두지 않습니다.
- U9 대사의 바뀐 질의는 `idx_settlement_event_aggregate`로 사건을 찾습니다. 기존 U9 대사 시험이 그대로 통과하면 됩니다.
