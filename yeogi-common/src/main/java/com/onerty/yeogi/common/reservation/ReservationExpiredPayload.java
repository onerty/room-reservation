package com.onerty.yeogi.common.reservation;

/**
 * 계약 C2 ReservationExpired 본문(봉투 필드 제외, U6 BR3.1). 두 필드로 고정해 회원·금액 정보가 들어가지 않게 합니다(NFR7.62).
 * {@code cancelType}은 늘 UNPAID_EXPIRED입니다.
 */
public record ReservationExpiredPayload(long reservationId, String cancelType) {
}
