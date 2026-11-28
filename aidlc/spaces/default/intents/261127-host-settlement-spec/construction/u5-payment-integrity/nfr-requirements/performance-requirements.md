# U5 성능 요구사항: 결제·환불 정합성 (u5-payment-integrity)

> 근거 문서: `construction/u5-payment-integrity/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR1, FR2, FR4, FR6, FR7, NFR2, NFR3, NFR8), `inception/contract-design/contract-summary.md`(C2, C3, C6, 5절), U4 NFR(같은 예약 행 잠금·사건 규칙)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR8.12 | 경합이 없는 결제 1건과 취소 1건(2박 예약)은 각각 로컬에서 1초 안에 응답합니다. 실패 조건은 10배(10초)입니다 | 통합 테스트에서 응답 시간을 측정해 출력(U4 NFR8.3과 같은 방식) | BR1.7, BR2.3 |
| NFR8.13 | 행 잠금 하나의 대기 한도는 3초입니다. 넘으면 409 l0001로 끝나고 요청이 무한히 묶이지 않습니다. 결제는 예약 행 하나만 잠그므로 최악 대기는 약 3초입니다. 취소는 예약 행과 숙박일마다 재고 행을 잠그므로 최악 대기는 약 3초 × (숙박일 + 1)입니다. 한도는 결제·취소 트랜잭션에만 걸고, 연결을 풀에 돌려줄 때 원래 값으로 되돌립니다 | 통합 테스트: 시험 트랜잭션이 예약 행을 잡은 동안 결제가 3초대에 409, 연결의 대기 설정 복원 | BR1.2, U4 NFR8.4, NFR 리뷰 1차 |
