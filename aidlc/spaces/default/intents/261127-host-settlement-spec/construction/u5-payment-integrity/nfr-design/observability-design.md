# U5 관찰성 설계: 결제·환불 정합성 (u5-payment-integrity)

> 근거 문서: `construction/u5-payment-integrity/nfr-requirements/`(전체), `construction/u5-payment-integrity/functional-design/`(BR1~BR6), `inception/contract-design/contract-summary.md`(C2, C3, C6), 기존 코드(`yeogi-customer` payment·reservation·security, `yeogi-common` reservation·settlement.outbox)

| 로그 | 수준 | 내용 | 근거 |
|---|---|---|---|
| `payment.pay result=success reservationId=… paymentId=…` | INFO | 결제 성공 | NFR7.57 |
| `payment.pay result=rejected reservationId=… reason=<forbidden\|not_pending\|legacy_pending\|no_attribution\|amount_mismatch\|lock_timeout\|conflict>` | INFO | 결제 거부 | NFR7.57 |
| `payment.cancel result=success reservationId=… refundId=…` | INFO | 취소 성공 | NFR7.58 |
| `payment.cancel result=rejected reservationId=… reason=…` | INFO | 취소 거부 | NFR7.58 |
| `migration.legacy_pending_payments count=…` | INFO(0)·WARN(1 이상) | V7 뒤 연결된 PENDING 결제 수 | NFR7.55 |

- 금액·본문·개인정보는 남기지 않습니다(NFR7.50).
- 상태 이력은 사건이 기록 수단입니다. 결제 → 취소 한 번에 사건 4건이고, 예약 생성 사건까지 5건입니다(NFR7.59).
