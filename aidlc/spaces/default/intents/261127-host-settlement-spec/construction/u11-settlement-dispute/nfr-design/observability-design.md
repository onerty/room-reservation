# U11 관측 설계: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서: `construction/u11-settlement-dispute/nfr-requirements/`(전체), `construction/u11-settlement-dispute/functional-design/`(BR1~BR4), `inception/contract-design/contract-summary.md`(C7·C8·C9), U10 코드(`settlement-service/src/settlement/statement/` service·aggregate·api·consistency, `tests/db/statement/conftest.py`)

| 로그(로거 `statement.dispute`) | 수준 | 언제 | 근거 |
|---|---|---|---|
| `statement.dispute result=submitted disputeId=… statementId=…` | INFO | 이의 제기 커밋 뒤 | NFR7.74 |
| `statement.dispute result=rejected statementId=… reason=<not_found\|not_allowed\|already_open>` | INFO | 이의 제기 거부 | NFR7.74 |
| `statement.dispute result=approved disputeId=… statementId=… adjustmentId=…` | INFO | 승인 커밋 뒤 | NFR7.75 |
| `statement.dispute result=rejected_decision disputeId=… statementId=…` | INFO | 반려 커밋 뒤 | NFR7.75 |
| `statement.dispute result=decision_refused disputeId=… reason=<not_found\|already_decided\|already_processed>` | INFO | 결정 거부 | NFR7.75 |

- 성공 로그는 `session.begin()` 블록을 나온 뒤(커밋 뒤) API 층에서 남깁니다.
- 내용·사유·금액·호스트 토큰은 남기지 않습니다(NFR6.34).
- 시험은 `caplog`로 형식과 금지 항목을 확인합니다(U10과 같은 방식).
- 반려 성공 로그는 `result=rejected_decision`입니다. 이의 제기 거부의 `result=rejected`와 구별하려는 것입니다. 요구사항 NFR7.75의 `rejected`를 이 이름으로 구체화합니다.
