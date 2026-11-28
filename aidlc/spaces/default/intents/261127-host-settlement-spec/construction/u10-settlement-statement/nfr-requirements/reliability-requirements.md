# U10 신뢰성 요구사항: 정산서 (u10-settlement-statement)

> 근거 문서: `construction/u10-settlement-statement/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(NFR1~NFR8), `inception/contract-design/contract-summary.md`(C7·C8, 5절), `inception/domain-design/decisions.md`(ADR-007, ADR-014, ADR-015)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR4.1 | 모든 정산서에서 Σ결제 − Σ환불 − Σ수수료 + Σ조정 = 합계이고, lineTotal·adjustmentTotal·totalAmount가 항목·조정에서 다시 계산한 값과 같습니다. 점검 함수는 불일치 목록을 돌려줍니다 | 통합 시험: 모든 시나리오 시험 끝에 점검 함수 결과가 비어 있어야 함. 불일치를 일부러 만든 시험에서는 잡아야 함 | NFR4, BR2.3 |
| NFR4.2 | 확정된 정산서는 저장된 입력으로 다시 계산하면 같은 금액입니다 | 통합 시험 | FR17.3, BR2.4 |
| NFR4.3 | 원천 환불 한 건은 정산 항목이나 조정 한 곳에만 반영되고, 대상 원천 거래는 정산 항목이나 늦은 거래 조정 한 곳에만 반영됩니다 | 통합 시험: 반영 작업 반복, 생성과 반영 작업 교차, 이월 대기 중 연속 부분 환불(리뷰 1차 Major) | FR14.5, FR18.4, BR1.4, BR5.1, BR5.2 |
| NFR7.39 | 확정 전에 대사 결과를 조회하고, 관련 경고는 사유 없이는 확정을 막습니다(사람 결정 Q1). 대사 결과를 읽지 못하면 확정은 503 RECONCILIATION_UNAVAILABLE입니다 | API 시험: 관련 격리 사건, 귀속 확인 건, 전역 빈틈만 있는 경우, 대사 조회 실패 | NFR7, BR8 |
| NFR7.40 | 확정 후 들어온 원천 거래·환불은 다음 반영 작업에서 빠짐없이 조정이나 초안 갱신으로 반영됩니다 | 통합 시험: 확정 직후 환불·늦은 거래, 처리 완료 뒤, 이월 대기 | NFR7, BR5.5 |
| NFR7.41 | 반영 작업에서 정산서 하나가 실패하면 그 정산서만 롤백하고 나머지는 계속합니다. 실패는 ERROR 로그로 남고 다음 주기에 다시 시도합니다. 생성 실패한 달은 RUNNING으로 남아 다시 시도됩니다 | 통합 시험: 실패 주입 | BR3.3, BR5.5, 계약 5절 |
