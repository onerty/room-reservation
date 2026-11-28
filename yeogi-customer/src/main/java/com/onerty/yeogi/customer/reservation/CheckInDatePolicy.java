package com.onerty.yeogi.customer.reservation;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * 지난 날짜 체크인 거부(#69, ADR-015). 업무 날짜는 KST로 판단합니다: 체크인이 KST 오늘보다 앞이면 400(r0010), 오늘은 허용합니다
 * (오늘 허용은 바꾸기 쉬운 기본값). 현재 시각은 주입한 {@link Clock}에서 얻고, Clock 빈이 없으면 UTC 시스템 시계를 씁니다
 * (customer의 기존 방식, StayCompletionRule·ReservationLifecycle과 같음).
 */
@Component
public class CheckInDatePolicy {

    static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");

    private final Clock clock;

    @Autowired
    public CheckInDatePolicy(ObjectProvider<Clock> clock) {
        this(clock.getIfAvailable(Clock::systemUTC));
    }

    CheckInDatePolicy(Clock clock) {
        this.clock = clock;
    }

    /** KST 오늘. */
    LocalDate today() {
        return LocalDate.now(clock.withZone(BUSINESS_ZONE));
    }

    /** 체크인이 KST 오늘보다 앞이면 거부합니다. null은 조건 검사(#64)가 먼저 거부하므로 여기서는 보지 않습니다. */
    public void requireNotPast(LocalDate checkIn) {
        if (checkIn != null && checkIn.isBefore(today())) {
            throw new YeogiException(ErrorType.RESERVATION_PAST_CHECK_IN);
        }
    }
}
