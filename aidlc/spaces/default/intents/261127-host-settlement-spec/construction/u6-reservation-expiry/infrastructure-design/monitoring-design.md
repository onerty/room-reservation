# U6 모니터링 설계: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서: `construction/u6-reservation-expiry/nfr-design/`(전체), `construction/u6-reservation-expiry/functional-design/functional-spec.md`(7절 구현 순서), `inception/domain-design/components.md`(ReservationExpiry), `construction/github-tracking.md`(구현 단계 실행 기준), `scripts/verify.sh`, `scripts/baseline/run-batch.sh`, `scripts/e2e/run-e2e.sh`

## Metrics (로그·실행 기록 기반)

| 지표 | 원천 | 뜻 |
|---|---|---|
| 실행 수와 상태 | `BATCH_JOB_EXECUTION`(작업 `ReservationExpireJob`) | 5분마다 한 건씩 COMPLETED가 쌓여야 정상 |
| 만료 수·건너뜀 수·실패 수 | `BATCH_STEP_EXECUTION` WRITE·FILTER·PROCESS_SKIP_COUNT, 요약 로그 `reservation.expire result=run` | 실패 수가 0이 아니면 그 실행의 EXIT_MESSAGE에서 예약 ID 확인 |
| 확인이 필요한 건 | WARN `result=needs_review` | 확정 결제가 연결된 PENDING 예약(이전 데이터) |
| 이전 PENDING 결제 정리 | INFO `result=expired … legacyPendingPaymentId=…` | U5 V7 뒤 남은 PENDING 결제가 연결된 예약이 만료된 기록 |
| 작업 시작 실패 | ERROR `result=launch_failed` | 스케줄러가 작업을 띄우지 못함 |

## SLIs

- **만료 지연**: 생성 후 15분 + 최대 5분 + 실행 시간 안에 PENDING 예약이 만료됩니다(ADR-010). 별도 측정 표는 두지 않습니다. 필요하면 `settlement_event`의 RESERVATION_EXPIRED `occurred_at`과 예약 `created_at`의 차이로 계산합니다.
- **실행 성공률**: 최근 실행 중 COMPLETED 비율. 실행이 10분 넘게 새로 생기지 않으면 배치 앱이 멈춘 것입니다.
- 이 단위는 알림 시스템을 더하지 않습니다(사이드 프로젝트 규모). 위 지표는 로그와 표 조회로 확인합니다.

## 로그 내용 제한 (NFR7.61)

- 로그에는 예약 ID, 이전 PENDING 결제 ID, 결과 분류, 건수, 오류 클래스 이름만 남깁니다.
- 회원·금액·예외 메시지는 남기지 않습니다. 시험이 로그 캡처로 확인합니다.
- 기존 `com.p6spy: DEBUG` 설정(SQL 값 기록)은 바꾸지 않습니다(알려진 한계).
