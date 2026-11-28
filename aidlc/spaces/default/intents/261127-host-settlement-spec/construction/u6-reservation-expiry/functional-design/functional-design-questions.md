# Functional Design 질문: U6 u6-reservation-expiry

명세(FR9, FR3.1, FR14.4, ADR-010, 계약 C2 `ReservationExpired`)로 정해지지 않은 결정은 한 가지입니다. 미결제 만료 때 예약에 연결된 이전 PENDING 결제 행을 어떻게 둘지이고, 정산 원천 데이터와 대사(U9)에 직접 영향을 주므로 사람이 정합니다. A가 권장안입니다.

Main의 배정 지시(2026-11-29, 메시지 7576f492)에는 "만료 시 `payment_cancel.cancel_type`=UNPAID_EXPIRED"가 있습니다. 그런데 이것은 승인된 계약·U9 동작과 맞지 않습니다(아래 배경). 그래서 구현 전에 보고하고 확인을 받습니다(U5 사람 답변의 "명세와 충돌하면 구현 전에 보고" 조건).

다음은 질문하지 않고 기본값으로 정합니다. 근거는 rules.md에 남깁니다(project.md Corrections).
- 주기 5분(FR9.1)
- 만료 기준 생성 후 15분(기존 값, FR9.2)
- 예약 한 건마다 트랜잭션, 예약 행 잠금(U5와 같은 순서)
- 실패한 건은 다음 실행에서 다시 처리하고 WARN 로그를 남김(FR9.3)

## Q1. 만료되는 예약에 연결된 이전 PENDING 결제 행 처리 (FR3.1, FR14.4, U5 사람 결정 Q1)

배경
- U5의 V7은 예약에 연결된 이전 PENDING 결제 행을 그대로 두었습니다. 그 예약의 결제는 409 p0003으로 막고, 미결제 만료로 정리하기로 했습니다. 기존 코드는 PENDING 행을 만들지 않으므로 대상은 V7 이전 데이터뿐입니다.
- 미결제 만료는 이미 예약에 `cancel_type = UNPAID_EXPIRED`를 남깁니다(U4 `ReservationLifecycle.expireUnpaid`). 만료 사건 `ReservationExpired`의 `cancelType`도 이 값입니다(계약 C2).
- `payment_cancel`은 환불 기록입니다. 그런데 만료에 `payment_cancel`(UNPAID_EXPIRED)을 만들면 다음과 충돌합니다.
  - 계약 C2 `PaymentRefunded.cancelType`은 CUSTOMER_CANCEL만 허용합니다. 환불 기록이 생겨도 보낼 사건이 없습니다.
  - U9 대사는 `payment_cancel` 행 수를 날짜별 원천 환불 수와 비교합니다. 그래서 만료 건마다 "원천에만 있음" 불일치가 생깁니다.
  - FR14.4는 미결제 만료를 정산 대상에서 뺍니다. 받은 돈이 없으므로 환불도 없습니다.

A. PENDING 결제 행은 바꾸지 않고 남깁니다. 만료는 예약만 정리합니다.
   - 예약 CANCELED, `reservation.cancel_type = UNPAID_EXPIRED`, 객실·재고 반환, 상태 변경 사건, `ReservationExpired` 사건
   - `payment_cancel`은 만들지 않습니다.
   - 만료된 예약은 PENDING이 아니므로 결제는 계속 409(r0002)입니다.
   - 남은 PENDING 행은 만료 로그에 `legacyPendingPaymentId`로 표시합니다. 그래서 PG 확인 등 사람이 정리할 때 찾을 수 있습니다.
   - Main 지시의 "cancel_type=UNPAID_EXPIRED"는 예약의 `cancel_type`으로 읽습니다. (권장)

B. PENDING 결제 행을 FAILED로 바꾸고, 결제 시도 표에 `LEGACY_PENDING → 만료` 기록을 남깁니다.
   - 환불 기록은 만들지 않습니다.
   - 단, PG 결과를 모른 채 "실패"로 확정하게 됩니다.

C. Main 지시대로 `payment_cancel`(cancel_type UNPAID_EXPIRED, 환불 금액 0)을 만듭니다.
   - 계약 C2와 U9 대사를 함께 바꿔야 합니다(명세 변경).
   - 환불 금액 0원 행은 U9 원천 환불의 금액 검사(1원 이상)와도 맞지 않습니다.

X. Other (please specify)

[Answer]: A

## 답변 기록

- Main이 배정 지시의 "만료 시 `payment_cancel.cancel_type`=UNPAID_EXPIRED"를 잘못된 지시로 철회했습니다(2026-11-29, 메시지 ced32bce). 미결제 만료는 결제·환불이 없으므로 `payment_cancel`을 만들지 않는 것이 계약 C2·U9 대사·FR14.4와 맞다고 확인했습니다.
- 사람이 2026-11-29에 Q1을 A로 답했습니다(메시지 aa4f3967).
