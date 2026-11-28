# U5 관찰성 요구사항: 결제·환불 정합성 (u5-payment-integrity)

> 근거 문서: `construction/u5-payment-integrity/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR1, FR2, FR4, FR6, FR7, NFR2, NFR3, NFR8), `inception/contract-design/contract-summary.md`(C2, C3, C6, 5절), U4 NFR(같은 예약 행 잠금·사건 규칙)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.57 | 결제마다 INFO 한 줄을 남깁니다: `payment.pay result=<success\|rejected> reservationId=<id> paymentId=<id>` 또는 `reason=<forbidden\|not_pending\|legacy_pending\|no_attribution\|amount_mismatch\|lock_timeout>` | 로그 캡처 테스트 | BR1, NFR7.50 |
| NFR7.58 | 취소마다 INFO 한 줄을 남깁니다: `payment.cancel result=<success\|rejected> reservationId=<id> refundId=<id>` 또는 `reason=...` | 로그 캡처 테스트 | BR2 |
| NFR7.59 | 결제·환불의 이력은 사건이 기록 수단입니다. 결제 → 취소 한 번이면 사건은 4건(결제: 예약 상태 변경·결제 완료, 취소: 예약 상태 변경·환불)이고, 예약 생성 사건 1건을 더하면 그 예약의 사건은 5건입니다. 결제 시도는 결제 시도 표에서 예약별로 읽을 수 있습니다 | 통합 테스트: 결제 → 취소 뒤 사건 유형·순서·본문과 시도 1건 | FR4.1, BR3.2, BR3.3, NFR 리뷰 1차 |
