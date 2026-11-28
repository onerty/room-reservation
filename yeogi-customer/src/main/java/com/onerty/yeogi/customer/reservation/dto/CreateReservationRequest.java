package com.onerty.yeogi.customer.reservation.dto;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;

import java.time.LocalDate;

public record CreateReservationRequest(
        Long userId,
        Long roomTypeId,
        LocalDate checkIn,
        LocalDate checkOut,
        int guestCount
) {

    /**
     * 예약자를 인증 주체로 정합니다(#63). 본문 userId는 생략할 수 있고, 적었다면 인증 주체와 같아야 합니다.
     * 다르면 다른 회원 이름으로 예약하려는 요청이라 403(r0007)입니다.
     */
    public CreateReservationRequest forUser(long authenticatedUserId) {
        if (userId != null && userId != authenticatedUserId) {
            throw new YeogiException(ErrorType.RESERVATION_USER_MISMATCH);
        }
        return new CreateReservationRequest(authenticatedUserId, roomTypeId, checkIn, checkOut, guestCount);
    }
}
