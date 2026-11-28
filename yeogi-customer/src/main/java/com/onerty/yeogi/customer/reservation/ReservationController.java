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
    private final CheckInDatePolicy checkInDatePolicy;

    @PostMapping("")
    public BaseResponse<CreateReservationResponse> reserve(@AuthenticationPrincipal CustomerUserDetails principal,
                                                           @RequestBody CreateReservationRequest request){
        // 순서: 인증(SecurityConfig, 401) → 예약 조건 검사(#64, 400 r0008) → 지난 체크인(#69, 400 r0010)
        //       → 본인 확인(#63, 403 r0007) → 예약(서비스: 객실 유형·호스트·정원(#68)·U4 잠금)
        request.check();
        checkInDatePolicy.requireNotPast(request.checkIn());
        CreateReservationResponse response = reservationService.reserveRoom(request.forUser(principal.getUserId()));
        return new BaseResponse.success<>(response);
    }
}
