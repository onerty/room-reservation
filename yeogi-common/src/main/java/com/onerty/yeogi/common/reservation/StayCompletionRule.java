package com.onerty.yeogi.common.reservation;

import com.onerty.yeogi.common.room.enums.ReservationStatus;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * 숙박 완료 판단(U4 BR3.1, FR3.2, ADR-006). 상태값이 아니라 규칙입니다: 결제 완료(RESERVED)이고 체크아웃 날짜가 KST 오늘보다 앞이면
 * 숙박 완료입니다. 체크아웃 다음 날 0시(KST)부터 참입니다. 저장하지 않고 사건도 만들지 않습니다.
 */
@Component
public class StayCompletionRule {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final Clock clock;

    @Autowired
    public StayCompletionRule(ObjectProvider<Clock> clock) {
        this(clock.getIfAvailable(Clock::systemUTC));
    }

    StayCompletionRule(Clock clock) {
        this.clock = clock;
    }

    public boolean isStayCompleted(ReservationStatus status, LocalDate checkOut) {
        return status == ReservationStatus.RESERVED && checkOut != null && checkOut.isBefore(LocalDate.now(clock.withZone(KST)));
    }
}
