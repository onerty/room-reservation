package com.onerty.yeogi.customer.payment;

import com.onerty.yeogi.customer.payment.dto.CreatePaymentResponse;

/**
 * 결제 결과(U5 functional-spec 3.1 7·8단계). 금액 불일치는 예외가 아니라 결과로 돌려줘서 결제 시도 저장이 커밋되게 하고,
 * 커밋된 뒤 컨트롤러가 400 r0003으로 응답합니다(REQUIRES_NEW를 쓰지 않음: 예약 행 잠금과 외래 키 때문에 스스로 기다리게 됨).
 */
public record PayResult(CreatePaymentResponse response) {

    static PayResult paid(CreatePaymentResponse response) {
        return new PayResult(response);
    }

    static PayResult amountMismatch() {
        return new PayResult(null);
    }

    public boolean isAmountMismatch() {
        return response == null;
    }
}
