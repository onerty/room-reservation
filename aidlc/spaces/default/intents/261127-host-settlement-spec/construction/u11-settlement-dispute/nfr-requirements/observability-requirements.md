# U11 관측 요구사항: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서: `construction/u11-settlement-dispute/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR21, NFR1~NFR8), `inception/contract-design/contract-summary.md`(C7·C8·C9, 5절), U10 NFR(정산서 잠금·이력·API 규칙)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.74 | 이의 제기마다 INFO `statement.dispute result=submitted disputeId=… statementId=…`, 거부는 INFO `result=rejected reason=<not_found\|not_allowed\|already_open>` 한 줄입니다 | 로그 캡처 시험 | BR1, NFR6.34 |
| NFR7.75 | 결정마다 INFO `statement.dispute result=approved\|rejected disputeId=… statementId=… adjustmentId=…`, 거부는 INFO `result=decision_refused disputeId=… reason=<not_found\|already_decided\|already_processed>` 한 줄입니다. 성공 로그는 커밋한 뒤에 남깁니다(이의 제기도 같음). 금액·내용·사유는 없습니다 | 로그 캡처 시험 | BR2, NFR6.34 |
