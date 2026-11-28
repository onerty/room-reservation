package com.onerty.yeogi.customer.payment.dto;

/** 결제 취소 요청(U5 C6). {@code reason}은 선택이고 255자 이하입니다(BR2.5). */
public record CancelPaymentRequest(
        Long reservationId,
        String reason
) {
}
