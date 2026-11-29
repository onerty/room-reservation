# U11 성능 요구사항: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서: `construction/u11-settlement-dispute/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR21, NFR1~NFR8), `inception/contract-design/contract-summary.md`(C7·C8·C9, 5절), U10 NFR(정산서 잠금·이력·API 규칙)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR1.8 | 경합이 없는 이의 제기·결정(승인 포함, 항목 1,000건 정산서) 한 건은 로컬에서 1초 안에 응답합니다. 이의 1,000건이 있을 때 관리자 목록 `limit=200` 한 번 조회는 1초 안입니다. 실패 조건은 10배(10초)입니다 | API 시험(`perf` 표시, U10 성능 시험과 같은 방식)에서 측정해 출력 | U10 NFR1.6·1.7과 같은 기준 |

- 이의는 사람이 내고 처리하므로 양이 적습니다. 1,000건은 여유를 둔 시험 규모입니다.
