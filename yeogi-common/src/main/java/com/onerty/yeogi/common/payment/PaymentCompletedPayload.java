package com.onerty.yeogi.common.payment;

import java.time.Instant;
import java.time.LocalDate;

/**
 * 계약 C2 PaymentCompleted 본문(봉투 필드 제외, U5 BR3.2). 귀속 스냅샷(예약 시점 숙소·호스트)과 확정 결제 값만 담습니다.
 * 회원·결제 수단 정보는 넣지 않습니다(NFR7.49).
 */
public record PaymentCompletedPayload(long reservationId, long accommodationId, long hostId, LocalDate checkOutDate,
                                      long paymentId, int amount, Instant paidAt) {
}
