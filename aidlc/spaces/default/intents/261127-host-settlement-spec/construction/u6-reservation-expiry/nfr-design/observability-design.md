# U6 관측 설계: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서: `construction/u6-reservation-expiry/nfr-requirements/`(전체), `construction/u6-reservation-expiry/functional-design/`(BR1~BR4), `inception/contract-design/contract-summary.md`(C2, C3), `inception/domain-design/decisions.md`(ADR-010, ADR-015), 기존 코드(`yeogi-batch` reservation·config, `yeogi-common` reservation·settlement.outbox)

| 로그(로거 `reservation.expire`) | 수준 | 언제 | 근거 |
|---|---|---|---|
| `reservation.expire result=run targets=… expired=… skipped=… failed=… noCreatedAt=… elapsedMs=…` | INFO | 실행마다 한 줄 | NFR7.69 |
| `reservation.expire result=expired reservationId=…` (이전 PENDING이면 ` legacyPendingPaymentId=…`) | INFO | 만료 한 건 | NFR7.70 |
| `reservation.expire result=needs_review reservationId=… paymentId=…` | WARN | 확정 결제가 연결된 PENDING | NFR7.70, BR2.3 |
| `reservation.expire result=failed reservationId=… error=<lock_timeout\|conflict\|예외 클래스 이름>` | WARN | 건별 실패 | NFR7.70, BR2.5 |
| `reservation.expire result=launch_failed error=<예외 클래스 이름>` | ERROR | 스케줄러가 작업을 띄우지 못함 | NFR8.21 |

- 실행 기록은 다음과 같이 남깁니다(NFR7.71).
  - 작업 상태: 늘 COMPLETED입니다. 태스크릿 밖 예외(조회 자체 실패)만 FAILED이고, 다음 주기에 다시 돕니다.
  - 단계 기록: READ_COUNT = 대상, WRITE_COUNT = 만료, FILTER_COUNT = 건너뜀(NOT_PENDING, NOT_DUE, NEEDS_REVIEW), PROCESS_SKIP_COUNT = 실패
  - EXIT_MESSAGE: `failedIds=1,2,3 (total=N)`이고 2,000자를 넘으면 잘라 앞부분과 total만 남깁니다.
- 요약 로그의 건너뜀 수는 NOT_PENDING·NOT_DUE·NEEDS_REVIEW를 합친 수입니다. NEEDS_REVIEW는 따로 WARN이 남습니다.
- 금액·회원·예외 메시지는 남기지 않습니다(security-design 2절).
- 시험은 `ListAppender`로 위 형식과 금지 항목(금액·닉네임)을 확인합니다. Spring Boot가 로그 설정을 다시 하는 경우는 출력 캡처로 확인합니다.
