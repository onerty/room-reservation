# U11 동시성 요구사항: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서: `construction/u11-settlement-dispute/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR21, NFR1~NFR8), `inception/contract-design/contract-summary.md`(C7·C8·C9, 5절), U10 NFR(정산서 잠금·이력·API 규칙)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR3.23 | 같은 이의를 두 관리자가 동시에 결정하면 하나만 반영됩니다. 조정은 많아야 1건이고 다른 요청은 409 DISPUTE_ALREADY_DECIDED입니다 | 동시성 DB 시험(두 세션, 승인 둘·승인과 반려) | BR2.3, NFR3 |
| NFR3.24 | 지급 기록과 승인이 같은 정산서에 겹치면 하나만 반영됩니다. 지급이 먼저 커밋되면 승인은 409 STATEMENT_ALREADY_PROCESSED이고 조정·이의 변경이 없습니다. 승인이 먼저면 지급은 version 충돌로 409입니다 | 동시성 DB 시험: 순서를 고정한 두 경우 | FR21.1, BR2.5, decisions.md 지급·이의 경합 |
| NFR3.25 | 같은 정산서에 이의 제기 두 건이 동시에 오면 하나만 접수되고 다른 하나는 409 DISPUTE_ALREADY_OPEN입니다. 교착(1213)이나 500은 없습니다 | 동시성 DB 시험 | BR1.4, BR3.1 |
