package com.onerty.yeogi.customer.room.dto;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.util.Checkable;

import java.time.LocalDate;

/**
 * GET /api/rooms/{accommodationId}/rooms 요청. accommodationId는 경로 변수, 나머지는 쿼리 파라미터에서
 * 같은 이름으로 바인딩됩니다(@ModelAttribute 생성자 바인딩은 컴포넌트 이름으로 값을 찾습니다).
 */
public record SearchAccommodationRoomRequest(
        Long accommodationId,
        LocalDate checkIn,
        LocalDate checkOut,
        Integer guestCount
) implements Checkable {

    @Override
    public void check() {
        if (accommodationId == null || checkIn == null || checkOut == null
                || guestCount == null
                || !checkOut.isAfter(checkIn) || guestCount < 1) {
            throw new YeogiException(ErrorType.ROOM_SEARCH_INVALID_CONDITION);
        }
    }
}
