package com.onerty.yeogi.customer.reservation.dto;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.util.Checkable;

import java.time.LocalDate;

public record CreateReservationRequest(
        Long userId,
        Long roomTypeId,
        LocalDate checkIn,
        LocalDate checkOut,
        Integer guestCount
) implements Checkable {

    /**
     * 예약 조건 검사(#64, #20·#50과 같은 방식). 객실 유형·체크인·체크아웃·인원은 필수이고, 체크아웃은 체크인 다음 날 이후,
     * 인원은 1명 이상입니다. 어기면 400(r0008)이고 잠금·차감 전에 거부합니다. userId는 {@link #forUser}가 다룹니다.
     */
    @Override
    public void check() {
        if (roomTypeId == null || checkIn == null || checkOut == null || guestCount == null
                || !checkOut.isAfter(checkIn) || guestCount < 1) {
            throw new YeogiException(ErrorType.RESERVATION_INVALID_CONDITION);
        }
    }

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
