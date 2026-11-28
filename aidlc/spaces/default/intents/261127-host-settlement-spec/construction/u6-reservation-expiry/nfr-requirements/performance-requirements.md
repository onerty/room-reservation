# U6 성능 요구사항: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서: `construction/u6-reservation-expiry/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR3.1, FR4.1, FR9, FR14.4, NFR3, NFR8), `inception/contract-design/contract-summary.md`(C2, C3), `inception/domain-design/decisions.md`(ADR-010, ADR-015), U5 NFR(같은 예약 행 잠금)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR8.17 | 만료 대상 1,000건(각 2박) 한 번의 실행은 로컬에서 60초 안에 끝납니다. 실패 조건은 10배(600초)입니다 | 통합 테스트에서 실행 시간을 측정해 출력 | ADR-010(건별 트랜잭션의 처리량 감소를 수용), BR2.1 |
| NFR8.18 | 한 건이 잠금을 기다려도 그 건의 대기는 3초로 끝나고, 실행 전체가 묶이지 않습니다. 잠긴 예약 하나가 있어도 다른 대상은 같은 실행에서 만료됩니다 | 통합 테스트: 한 예약 행을 다른 트랜잭션이 잡은 채 실행 | BR2.1, BR2.5, U5 NFR8.13 |

- 현재 규모(사이드 프로젝트)에서는 만료 대상이 실행당 수십 건 이하입니다. 1,000건은 여유를 둔 시험 규모입니다.
- 페이지 크기와 한 실행의 전체 처리 상한(FD BR1.2)은 설정 속성입니다. 기본값은 페이지 200건, 전체 상한 10,000건이고, 전체 상한은 NFR8.17의 1,000건 이상이어야 합니다. NFR3.21 시험은 페이지 크기만 작게 바꿉니다.
