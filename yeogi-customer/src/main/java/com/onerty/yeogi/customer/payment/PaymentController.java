package com.onerty.yeogi.customer.payment;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.util.BaseResponse;
import com.onerty.yeogi.customer.payment.dto.CancelPaymentRequest;
import com.onerty.yeogi.customer.payment.dto.CancelPaymentResponse;
import com.onerty.yeogi.customer.payment.dto.CreatePaymentRequest;
import com.onerty.yeogi.customer.payment.dto.CreatePaymentResponse;
import com.onerty.yeogi.customer.security.CustomerUserDetails;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * 결제·취소(U5 계약 C6). 경로와 성공 응답 형식은 그대로이고, 요청자는 토큰의 회원입니다(인증은 SecurityConfig, 401).
 */
@RestController
@RequestMapping("/api/payment")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @PostMapping
    public BaseResponse<CreatePaymentResponse> pay(@AuthenticationPrincipal CustomerUserDetails principal,
                                                   @RequestBody CreatePaymentRequest request) {
        PayResult result = paymentService.pay(request, principal.getUserId());
        // 금액 불일치는 결제 시도가 커밋된 뒤 400 r0003으로 응답합니다(functional-spec 3.1 7단계).
        if (result.isAmountMismatch()) {
            throw new YeogiException(ErrorType.RESERVATION_AMOUNT_MISMATCH);
        }
        return new BaseResponse.success<>(result.response());
    }

    @DeleteMapping
    public BaseResponse<CancelPaymentResponse> cancelPayment(@AuthenticationPrincipal CustomerUserDetails principal,
                                                             @RequestBody CancelPaymentRequest request) {
        return new BaseResponse.success<>(paymentService.cancelPayment(request, principal.getUserId()));
    }
}
