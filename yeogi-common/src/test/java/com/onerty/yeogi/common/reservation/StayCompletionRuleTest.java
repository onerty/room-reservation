package com.onerty.yeogi.common.reservation;

import com.onerty.yeogi.common.room.enums.ReservationStatus;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/** 숙박 완료 판단(U4 BR3.1, FR3.2, ADR-006). KST 자정 경계와 JVM 시간대 무관성. testKst에서도 실행합니다. DB 없음. */
class StayCompletionRuleTest {

    static final LocalDate CHECK_OUT = LocalDate.of(2026, 12, 1);

    private static StayCompletionRule at(String instant) {
        return new StayCompletionRule(Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
    }

    @Test
    void notCompletedUntilMidnightKstAfterCheckOut() {
        // 2026-12-01 23:59:59 KST = 2026-12-01T14:59:59Z
        assertThat(at("2026-12-01T14:59:59Z").isStayCompleted(ReservationStatus.RESERVED, CHECK_OUT)).isFalse();
    }

    @Test
    void completedFromMidnightKstAfterCheckOut() {
        // 2026-12-02 00:00:00 KST = 2026-12-01T15:00:00Z
        assertThat(at("2026-12-01T15:00:00Z").isStayCompleted(ReservationStatus.RESERVED, CHECK_OUT)).isTrue();
    }

    @Test
    void checkOutDayItselfIsNotCompleted() {
        assertThat(at("2026-11-30T15:00:00Z").isStayCompleted(ReservationStatus.RESERVED, CHECK_OUT)).isFalse();
    }

    @Test
    void onlyPaidReservationsCanBeCompleted() {
        StayCompletionRule later = at("2027-01-01T00:00:00Z");
        assertThat(later.isStayCompleted(ReservationStatus.PENDING, CHECK_OUT)).isFalse();
        assertThat(later.isStayCompleted(ReservationStatus.CANCELED, CHECK_OUT)).isFalse();
        assertThat(later.isStayCompleted(ReservationStatus.RESERVED, CHECK_OUT)).isTrue();
        assertThat(later.isStayCompleted(ReservationStatus.RESERVED, null)).isFalse();
    }

    @Test
    void sameResultWhateverTheClockZone() {
        Instant justAfter = Instant.parse("2026-12-01T15:00:00Z");
        for (String zone : new String[]{"UTC", "Asia/Seoul", "America/Los_Angeles"}) {
            StayCompletionRule rule = new StayCompletionRule(Clock.fixed(justAfter, ZoneId.of(zone)));
            assertThat(rule.isStayCompleted(ReservationStatus.RESERVED, CHECK_OUT)).as(zone).isTrue();
        }
    }

    @Test
    void monthBoundaryUsesKstDate() {
        // 2026-12-31 체크아웃: 2026-12-31T15:00:00Z(KST 2027-01-01 00:00)부터 완료
        LocalDate yearEnd = LocalDate.of(2026, 12, 31);
        assertThat(at("2026-12-31T14:59:59Z").isStayCompleted(ReservationStatus.RESERVED, yearEnd)).isFalse();
        assertThat(at("2026-12-31T15:00:00Z").isStayCompleted(ReservationStatus.RESERVED, yearEnd)).isTrue();
    }
}
