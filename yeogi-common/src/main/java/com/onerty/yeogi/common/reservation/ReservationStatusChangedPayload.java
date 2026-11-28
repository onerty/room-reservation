package com.onerty.yeogi.common.reservation;

/**
 * 계약 C2 ReservationStatusChanged 본문(봉투 필드 제외). 네 필드로 고정해 개인정보가 들어가지 않게 합니다(U4 NFR7.12).
 * {@code previousStatus}는 생성 사건에서 null입니다.
 */
public record ReservationStatusChangedPayload(long reservationId, String previousStatus, String newStatus, String cause) {
}
