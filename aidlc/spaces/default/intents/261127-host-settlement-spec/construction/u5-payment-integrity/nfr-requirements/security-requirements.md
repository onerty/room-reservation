# U5 보안 요구사항: 결제·환불 정합성 (u5-payment-integrity)

> 근거 문서: `construction/u5-payment-integrity/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR1, FR2, FR4, FR6, FR7, NFR2, NFR3, NFR8), `inception/contract-design/contract-summary.md`(C2, C3, C6, 5절), U4 NFR(같은 예약 행 잠금·사건 규칙)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.46 | 결제(POST)와 취소(DELETE) `/api/payment`는 고객 토큰이 있어야 합니다. 없거나 잘못되면 401입니다. 지금 `JwtAuthenticationFilter`는 `/api/users`·`/api/reservation`에만 걸리고 `SecurityConfig`는 `/api/**`를 허용하므로, 두 곳에 `/api/payment`를 더합니다. 요청자는 본문의 userId가 아니라 토큰의 회원입니다 | API 테스트: POST·DELETE 각각 토큰 없음·만료·위조 401, 본문 userId 무시 | FR7.1, 계약 C6, BR1.1, BR2.1, NFR 리뷰 1차 |
| NFR7.47 | 다른 회원의 예약을 결제·취소하면 403 p0002이고, 예약·결제·시도·환불 기록·재고·사건이 하나도 바뀌지 않습니다 | API 테스트: 두 고객, 요청 전후 DB 상태 비교 | FR7.1, BR1.1 |
| NFR7.48 | 결제 시도 기록에는 요청 금액, 기대 금액, 결과, 요청자, 시각만 남기고 결제 수단 정보는 저장하지 않습니다(지금도 없음) | 코드 리뷰, 엔티티 열 목록 | ADR-008 보안 |
| NFR7.49 | 결제·환불 사건 본문에는 계약 C2 필드만 넣습니다. 고객 ID·이메일·전화번호는 넣지 않습니다 | 단위 테스트: 직렬화한 본문의 필드 목록이 정확히 계약과 같음 | C2, U2 본문 규칙 |
| NFR7.50 | 결제·취소 로그에는 예약 ID, 결제 ID, 결과 분류만 남기고 금액·요청 본문·개인정보는 남기지 않습니다 | 로그 캡처 테스트 | 구현 단계 Security 규칙 |
| NFR5.5 | 결제 시도와 환불 기록에는 삭제 경로가 없습니다. V7은 DDL·INSERT…SELECT·UPDATE·ADD COLUMN만 쓰고 마이그레이션 검사를 통과합니다 | `check-destructive.sh`(verify.sh 단계 1), 코드 검색(삭제 메서드 없음) | NFR5, BR4.1 |
