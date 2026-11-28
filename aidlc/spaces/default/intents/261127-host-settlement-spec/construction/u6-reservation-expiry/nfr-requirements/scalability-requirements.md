# U6 확장성·동시성 요구사항: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서: `construction/u6-reservation-expiry/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR3.1, FR4.1, FR9, FR14.4, NFR3, NFR8), `inception/contract-design/contract-summary.md`(C2, C3), `inception/domain-design/decisions.md`(ADR-010, ADR-015), U5 NFR(같은 예약 행 잠금)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR3.19 | 만료 실행 둘이 같은 대상에 겹쳐도(앱 두 개) 한 예약은 한 번만 만료됩니다. 만료 사건·상태 변경 사건은 각 1건이고 재고는 숙박일마다 정확히 1 돌아옵니다 | 동시성 통합 테스트(래치로 두 실행 동시 출발) | BR2.1, BR2.2, NFR3 |
| NFR3.20 | 결제와 만료가 같은 예약에 겹치면 하나만 반영됩니다. (a) 만료가 먼저 잠그면 결제는 409 r0002이고 확정 결제·결제 사건이 없습니다 (b) 결제가 먼저 커밋되면 만료는 건너뛰고 재고를 돌려주지 않습니다 | 동시성 통합 테스트: 시험 트랜잭션으로 순서를 고정한 두 경우 | ADR-010, BR2.2, unit-of-work U6 구현 메모 |
| NFR3.21 | 만료하지 않고 건너뛰는 예약(확정 결제 연결, 반복 실패)이 페이지 크기보다 많이 앞에 있어도, 뒤의 정상 대상은 같은 실행에서 만료됩니다 | 통합 테스트: 페이지 크기를 작게 설정하고 건너뛸 예약을 앞에 둠 | BR1.2, FD 리뷰 1차 Major |
| NFR3.22 | 잠금은 DB 행 잠금과 `@Version`만 씁니다. 같은 프로세스 안에서 실행이 겹치지 않습니다(고정 지연 단일 스케줄) | 코드 리뷰, 시험(실행 중 다음 실행이 시작되지 않음) | ADR-010 "실행 사이 겹침 방지", BR1.1 |
