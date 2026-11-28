package com.onerty.yeogi.common.payment;

import java.time.Instant;

/**
 * 계약 C2 PaymentRefunded 본문(봉투 필드 제외, U5 BR3.3). 환불 기록 한 건당 한 건이며 {@code refundId}가 조정 멱등 키입니다
 * (ADR-012). {@code cancelType}은 U5에서 늘 CUSTOMER_CANCEL입니다.
 */
public record PaymentRefundedPayload(long reservationId, long paymentId, long refundId, int refundAmount, Instant canceledAt,
                                     String cancelType) {
}
