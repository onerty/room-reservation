# U5 논리 구성: 결제·환불 정합성 (u5-payment-integrity)

> 근거 문서: `construction/u5-payment-integrity/nfr-requirements/`(전체), `construction/u5-payment-integrity/functional-design/`(BR1~BR6), `inception/contract-design/contract-summary.md`(C2, C3, C6), 기존 코드(`yeogi-customer` payment·reservation·security, `yeogi-common` reservation·settlement.outbox)

## 1. 구성 요소

| 구성 요소 | 위치 | 책임 | 근거 |
|---|---|---|---|
| `PaymentAttempt` 엔티티, `PaymentAttemptResult` 열거 | yeogi-common `room` | 결제 시도 표(V7과 같은 이름·타입). 결과 SUCCEEDED·AMOUNT_MISMATCH·LEGACY_FAILED·LEGACY_PENDING | entities.md |
| `Payment` 변경 | yeogi-common `room` | `createdAt`·`updatedAt` 열 추가(UTC) | FR4.2 |
| `PaymentCancel` 변경 | yeogi-common `room` | `cancelType`(문자열 열거)·`createdAt` 추가 | FR2.1 |
| `ErrorType` 추가 | yeogi-common `exception` | `PAYMENT_RESERVATION_FORBIDDEN`(p0002, 403), `PAYMENT_PENDING_REVIEW`(p0003, 409) | BR1.1, BR1.4 |
| `PaymentCompletedPayload`, `PaymentRefundedPayload` | yeogi-common `settlement.outbox` 근처(`payment` 패키지) | 계약 C2 본문(필드 고정, 개인정보 없음) | BR3.2, BR3.3, NFR7.49 |
| `PaymentAttemptRepository` | yeogi-customer `payment` | 시도 저장 | BR1.6 |
| `ReservationRepository` 추가 메서드 | yeogi-customer `reservation` | 예약 행 배타 잠금 조회(`@Lock(PESSIMISTIC_WRITE)`) | BR1.2 |
| `PaymentService` 다시 씀 | yeogi-customer `payment` | 결제(흐름 3.1)·취소(흐름 3.2)를 각각 하나의 트랜잭션(READ COMMITTED)으로. 결과를 `PayResult`(성공·금액 불일치)로 돌려주고, 잠금 대기 3초 설정·복원, 잠금 실패·`@Version` 충돌은 `LockFailures`로 판정 | BR1, BR2, NFR8.13 |
| `PaymentController` 변경 | yeogi-customer `payment` | `@AuthenticationPrincipal`로 회원 ID를 받아 넘김. `PayResult`가 금액 불일치면 커밋된 뒤 400 r0003으로 바꿈 | BR1.1, BR1.6 |
| `JwtAuthenticationFilter`·`SecurityConfig` 변경 | yeogi-customer `security` | 필터 적용 경로에 `/api/payment` 추가, POST·DELETE `/api/payment`를 `authenticated()`로 | NFR7.46 |
| V7 마이그레이션 | yeogi-migration | 결제 시도 표, 기존 행 복사, FAILED 연결 해제, 열 추가(entities.md "Flyway V7 데이터 처리") | BR4 |
| `LegacyPaymentCheck` | yeogi-migration | Flyway 적용 뒤(`afterMigrate` 콜백) 예약에 연결된 PENDING 결제 수를 INFO/WARN 로그로 남김 | BR4.2, NFR7.55 |
| U9 질의 수정 | settlement-service `source_ingestion/source.py` | `source_backfill_targets`에 결제 상태 조건(COMPLETED·CANCELED) 추가 | BR5.1 |
| 기준선 키트 갱신 | `scripts/baseline/run-scenarios.sh` | PY1~PY3에 예약한 고객의 토큰, PY4에 401·403 p0002 확인 | NFR8.15 |
| 끝단 간 확장 | `yeogi-customer` 시험 + `settlement-service/tests/e2e` | 실제 결제·취소 API의 사건 → U9 → U10 정산서·환불 조정 | NFR7.56 |

## 2. 의존 방향

- `PaymentController` → `PaymentService` → `ReservationRepository`(잠금)·`PaymentRepository`·`PaymentAttemptRepository`·U4 `ReservationLifecycle`·U2 `SettlementEventRecorder`
- `ReservationLifecycle`은 `ReservationInventory`로 재고·객실을 반환합니다(취소). U5는 재고를 직접 고치지 않습니다.
- 기존 `RoomTypeStockRepository` 직접 갱신 코드(취소 재고 복구)는 지웁니다.
