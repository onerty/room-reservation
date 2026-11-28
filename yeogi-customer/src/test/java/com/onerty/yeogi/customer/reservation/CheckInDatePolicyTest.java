package com.onerty.yeogi.customer.reservation;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** #69 체크인 날짜는 KST 오늘 이후(오늘 포함)만 허용. KST 자정은 UTC 15:00입니다. */
class CheckInDatePolicyTest {

    private static final LocalDate NOV_28 = LocalDate.of(2026, 11, 28);
    private static final LocalDate NOV_29 = LocalDate.of(2026, 11, 29);
    private static final LocalDate NOV_30 = LocalDate.of(2026, 11, 30);

    private static CheckInDatePolicy at(String instant) {
        return new CheckInDatePolicy(Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
    }

    private static void assertRejected(CheckInDatePolicy policy, LocalDate checkIn) {
        assertThatThrownBy(() -> policy.requireNotPast(checkIn)).isInstanceOfSatisfying(YeogiException.class,
                e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.RESERVATION_PAST_CHECK_IN));
    }

    private static void assertAllowed(CheckInDatePolicy policy, LocalDate checkIn) {
        assertThatCode(() -> policy.requireNotPast(checkIn)).doesNotThrowAnyException();
    }

    @Test
    void lastSecondBeforeKstMidnightStillTreatsNov29AsToday() {
        CheckInDatePolicy policy = at("2026-11-29T14:59:59Z"); // KST 2026-11-29 23:59:59
        assertThat(policy.today()).isEqualTo(NOV_29);
        assertAllowed(policy, NOV_29);   // 오늘 허용
        assertAllowed(policy, NOV_30);
        assertRejected(policy, NOV_28);  // 어제 거부
    }

    @Test
    void kstMidnightAtUtc1500MakesNov29ThePast() {
        CheckInDatePolicy policy = at("2026-11-29T15:00:00Z"); // KST 2026-11-30 00:00:00
        assertThat(policy.today()).isEqualTo(NOV_30);
        assertRejected(policy, NOV_29);
        assertAllowed(policy, NOV_30);
    }

    @Test
    void usesKstDateNotUtcDate() {
        // UTC로는 아직 11-29이지만 KST로는 11-30입니다. UTC 날짜로 판단했다면 11-29가 허용됐을 것입니다.
        CheckInDatePolicy policy = at("2026-11-29T16:00:00Z");
        assertRejected(policy, NOV_29);
        // UTC로는 11-29 00:30, KST로는 11-29 09:30
        assertAllowed(at("2026-11-29T00:30:00Z"), NOV_29);
        assertRejected(at("2026-11-29T00:30:00Z"), NOV_28);
    }

    @Test
    void clockZoneDoesNotChangeTheBusinessDate() {
        Instant instant = Instant.parse("2026-11-29T15:00:00Z");
        CheckInDatePolicy newYork = new CheckInDatePolicy(Clock.fixed(instant, ZoneId.of("America/New_York")));
        assertThat(newYork.today()).isEqualTo(NOV_30);
        assertRejected(newYork, NOV_29);
    }

    @Test
    void farFutureAndNullAreNotRejectedHere() {
        CheckInDatePolicy policy = at("2026-11-29T03:00:00Z");
        assertAllowed(policy, LocalDate.of(2031, 1, 1));
        assertAllowed(policy, null); // null은 조건 검사(#64, r0008)가 먼저 거부합니다
    }
}
