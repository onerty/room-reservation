package com.onerty.yeogi.customer.reservation;

import com.onerty.yeogi.common.util.BaseResponse;
import com.onerty.yeogi.customer.reservation.dto.CreateReservationRequest;
import com.onerty.yeogi.customer.reservation.dto.CreateReservationResponse;
import com.onerty.yeogi.customer.security.CustomerUserDetails;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reservation")
@RequiredArgsConstructor
public class ReservationController {

    private final ReservationService reservationService;

    @PostMapping("")
    public BaseResponse<CreateReservationResponse> reserve(@AuthenticationPrincipal CustomerUserDetails principal,
                                                           @RequestBody CreateReservationRequest request){
        // 인증은 SecurityConfig가 요구합니다(없으면 401). 예약자는 토큰의 회원입니다(#63).
        CreateReservationResponse response = reservationService.reserveRoom(request.forUser(principal.getUserId()));
        return new BaseResponse.success<>(response);
    }
}
