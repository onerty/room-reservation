# U11 성능 설계: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서: `construction/u11-settlement-dispute/nfr-requirements/`(전체), `construction/u11-settlement-dispute/functional-design/`(BR1~BR4), `inception/contract-design/contract-summary.md`(C7·C8·C9), U10 코드(`settlement-service/src/settlement/statement/` service·aggregate·api·consistency, `tests/db/statement/conftest.py`)

- **이의 제기**: 정산서 잠금 읽기 1번, 열린 이의 조회 1번(인덱스 `(statement_id, status)`), INSERT 2번입니다.
- **결정**: 이의 잠금 1번, U10 `add_adjustment`, UPDATE 1번, INSERT 1번입니다.
  - U10 조정은 정산서 합계를 항목·조정 합으로 다시 계산합니다. 그래서 항목 1,000건 정산서로 측정합니다(NFR1.8).
- **목록**: 인덱스 `(status, submitted_at)`, `limit ≤ 200`입니다. 정산서·숙소 정보는 같은 질의의 조인으로 가져옵니다(N+1 없음).
- **측정**: `tests/db/statement/dispute/test_dispute_performance.py`(`perf` 표시)가 승인 한 건, 이의 제기 한 건, 1,000건 중 `limit=200` 목록의 시간을 출력합니다. 실패 조건은 10초입니다.
