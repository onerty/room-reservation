# U5 모니터링 설계: 결제·환불 정합성 (u5-payment-integrity)

> 근거 문서: `construction/u5-payment-integrity/nfr-design/`(전체), `construction/u5-payment-integrity/functional-design/functional-spec.md`(6절 구현 순서), `inception/domain-design/components.md`(외부 의존성), `construction/github-tracking.md`(구현 단계 실행 기준), `scripts/verify.sh`, `scripts/migration/README.md`, `scripts/e2e/run-e2e.sh`

## Metrics (로그 기반)

외부 모니터링 도구는 없습니다. observability-design의 로그 줄이 지표 역할을 합니다.

| 지표 | 출처 | 기준 |
|---|---|---|
| 결제 성공·거부 | `payment.pay result=… reason=…` | 거부 사유별 건수. `lock_timeout`·`conflict`가 늘면 경합 확인 |
| 취소 성공·거부 | `payment.cancel result=… reason=…` | 같음 |
| 기존 PENDING 결제 | `migration.legacy_pending_payments count=…` | 0이 정상, 1 이상이면 WARN(사람이 정리 방법을 정함, 사람 결정 Q1) |

## SLIs

- 결제·취소 응답 1초(NFR8.12, 통합 시험 측정)
- 사건 정합성: 결제 → 취소마다 사건 4건(NFR7.59). 정산 쪽 대사(U9)의 결제·환불 날짜별 건수 불일치 0건(NFR7.56 끝단 간)

## 로그 내용 제한 (NFR7.50)

- 결제·취소 로그에는 예약·결제·환불 ID와 결과 분류만 남깁니다. 금액, 요청 본문, 사유 문구, 회원 이메일·전화번호는 남기지 않습니다.
- 확인: `PaymentFlowTest`가 로그를 캡처해 금액·사유 문자열이 없는지 봅니다.
