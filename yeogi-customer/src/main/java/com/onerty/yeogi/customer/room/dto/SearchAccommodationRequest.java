package com.onerty.yeogi.customer.room.dto;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.util.Checkable;
import org.springframework.util.StringUtils;

import java.time.LocalDate;

/**
 * GET /api/rooms/page·/scroll 숙소 검색 조건. 검색 쿼리가 null을 받을 수 없는 네 값이 모두 필수입니다(#50):
 * location(eq), checkIn·checkOut(숙박 일수 계산), guestCount(정원 비교). 체크아웃은 체크인 다음 날 이후, 인원은 1명 이상입니다.
 */
public record SearchAccommodationRequest(
        String location,
        LocalDate checkIn,
        LocalDate checkOut,
        Integer guestCount
) implements Checkable {

    @Override
    public void check() {
        if (!StringUtils.hasText(location) || checkIn == null || checkOut == null || guestCount == null
                || !checkOut.isAfter(checkIn) || guestCount < 1) {
            throw new YeogiException(ErrorType.ROOM_SEARCH_INVALID_CONDITION);
        }
    }
}
