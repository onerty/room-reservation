package com.onerty.yeogi.batch.backfill;

import com.onerty.yeogi.batch.room.RoomGenerationJobRunner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.TimeZone;

import static com.onerty.yeogi.batch.backfill.BackfillFixture.AFTER_T;
import static com.onerty.yeogi.batch.backfill.BackfillFixture.BEFORE_T;
import static com.onerty.yeogi.batch.backfill.BackfillFixture.PRICE;
import static com.onerty.yeogi.batch.backfill.BackfillFixture.WINDOW;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 대상 조건과 건별 처리(U7 BR1.2, BR1.3, BR2, NFR7.82, NFR7.85, NFR5.8). 실제 MySQL 격리 스키마가 필요합니다.
 */
@SpringBootTest(properties = "yeogi.batch.settlement-backfill.operation-started-at=" + BackfillFixture.STARTED_AT)
class SettlementBackfillFlowTest {

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private BackfillTargetQuery query;
    @Autowired private ReservationBackfill backfill;

    private BackfillFixture fx;

    @BeforeEach
    void setUp() {
        fx = BackfillFixture.create(jdbc);
    }

    @AfterEach
    void tearDown() {
        fx.cleanUp();
    }

    private BackfillOutcome.Result run(long id) {
        return backfill.backfillOne(id, WINDOW).result();
    }

    private boolean listed(long id) {
        return query.page(WINDOW, id - 1, 1).contains(id);
    }

    @Test
    void completedReservationIsRecordedForReviewWithUtcTimes() {
        long id = fx.legacy().create();
        assertThat(listed(id)).isTrue();
        assertThat(run(id)).isEqualTo(BackfillOutcome.Result.RECORDED);

        assertThat(fx.judged(id)).isEqualTo("NEEDS_REVIEW|[\"CANCEL_UNCERTAIN\"]");
        assertThat(fx.payload(id, "reservationId")).isEqualTo(String.valueOf(id));
        assertThat(fx.payload(id, "checkOutDate")).isEqualTo("2020-07-10");
        assertThat(fx.payload(id, "paymentId")).isEqualTo(String.valueOf(fx.paymentId(id)));
        assertThat(fx.payload(id, "amount")).isEqualTo(String.valueOf(PRICE));
        assertThat(fx.payload(id, "paidAt")).isEqualTo("2020-05-10T03:00:00Z");
        assertThat(fx.payload(id, "canceled")).isEqualTo("null");
        assertThat(fx.payload(id, "backfilledRefundAmount")).isEqualTo("null");
        assertThat(fx.payload(id, "attribution.hostId")).isEqualTo(String.valueOf(fx.hostId));
        assertThat(fx.payload(id, "attribution.accommodationId")).isEqualTo(String.valueOf(fx.accommodationId));
        LocalDateTime occurredAt = jdbc.queryForObject("SELECT occurred_at FROM settlement_event WHERE aggregate_type = 'RESERVATION' "
                + "AND aggregate_id = ?", LocalDateTime.class, id);
        assertThat(occurredAt).isBetween(BackfillFixture.utc(Instant.now().minusSeconds(60)), BackfillFixture.utc(Instant.now().plusSeconds(5)));
    }

    @Test
    void canceledReservationIsConfirmedWithTheRefundsBeforeStart() {
        long id = fx.canceled(BEFORE_T).create();
        assertThat(run(id)).isEqualTo(BackfillOutcome.Result.RECORDED);
        assertThat(fx.judged(id)).isEqualTo("CONFIRMED|[]");
        assertThat(fx.payload(id, "canceled")).isEqualTo("true");
        assertThat(fx.payload(id, "backfilledRefundAmount")).isEqualTo(String.valueOf(PRICE));
    }

    @Test
    void refundAtTheStartInstantIsNotSummed() {
        long atStart = fx.canceled(LocalDateTime.of(2020, 6, 15, 0, 0)).create();
        long justBefore = fx.canceled(LocalDateTime.of(2020, 6, 14, 23, 59, 59, 999_999_000)).create();
        run(atStart);
        run(justBefore);
        assertThat(fx.payload(atStart, "canceled") + fx.payload(atStart, "backfilledRefundAmount")).isEqualTo("false0");
        assertThat(fx.payload(justBefore, "canceled") + fx.payload(justBefore, "backfilledRefundAmount")).isEqualTo("true" + PRICE);
    }

    @Test
    void paidAtAndCheckOutBoundariesAreExact() {
        long paidAtStart = fx.legacy().paidAt(LocalDateTime.of(2020, 6, 15, 0, 0)).create();
        long paidJustBefore = fx.legacy().paidAt(LocalDateTime.of(2020, 6, 14, 23, 59, 59, 999_999_000)).create();
        long firstDay = fx.legacy().checkOut(LocalDate.of(2020, 6, 1)).create();
        long previousDay = fx.legacy().checkOut(LocalDate.of(2020, 5, 31)).create();

        assertThat(List.of(listed(paidAtStart), listed(paidJustBefore), listed(firstDay), listed(previousDay)))
                .containsExactly(false, true, true, false);
        assertThat(List.of(run(paidAtStart), run(paidJustBefore), run(firstDay), run(previousDay))).containsExactly(
                BackfillOutcome.Result.NOT_TARGET, BackfillOutcome.Result.RECORDED, BackfillOutcome.Result.RECORDED,
                BackfillOutcome.Result.NOT_TARGET);
    }

    @Test
    void boundariesAreTheSameInAnotherJvmTimeZone() {
        TimeZone before = TimeZone.getDefault();
        try {
            for (String zone : List.of("Asia/Seoul", "UTC")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone));
                assertThat(ZoneId.systemDefault()).isEqualTo(ZoneId.of(zone));
                // T의 KST 달이 UTC 달과 다른 경우(2020-06-30T15:00Z = 7월 1일 KST)
                assertThat(new BackfillWindow(Instant.parse("2020-06-30T15:00:00Z")).firstDay()).isEqualTo(LocalDate.of(2020, 7, 1));
                assertThat(new BackfillWindow(Instant.parse("2020-06-30T14:59:59Z")).firstDay()).isEqualTo(LocalDate.of(2020, 6, 1));
                assertThat(BackfillWindow.instant(WINDOW.startedAtForEntities())).isEqualTo(BackfillFixture.T);
            }
        } finally {
            TimeZone.setDefault(before);
        }
    }

    @Test
    void migratedAttemptsAndUnpaidReservationsAreNotTargets() {
        long noPayment = fx.legacy().status("PENDING").payment(null).create();
        long legacyPending = fx.legacy().status("PENDING").payment("PENDING").create();
        long failed = fx.legacy().status("PENDING").payment("FAILED").create();
        long noPaidAt = fx.legacy().paidAt(null).create();
        long detachedFailed = fx.legacy().status("PENDING").payment("FAILED").create();
        jdbc.update("UPDATE payment SET reservation_id = NULL WHERE reservation_id = ?", detachedFailed); // V7 LEGACY_FAILED

        for (long id : new long[]{noPayment, legacyPending, failed, noPaidAt, detachedFailed}) {
            assertThat(listed(id)).isFalse();
            assertThat(run(id)).isEqualTo(BackfillOutcome.Result.NOT_TARGET);
            assertThat(fx.events(id)).isZero();
        }
        assertThat(run(Long.MAX_VALUE)).isEqualTo(BackfillOutcome.Result.NOT_TARGET);
    }

    @Test
    void reservationWithPaymentCompletedEventIsSkipped() {
        long evented = fx.legacy().create();
        fx.paymentEvent(evented, "PAYMENT_COMPLETED");
        long refundOnly = fx.canceled(BEFORE_T).create();
        fx.paymentEvent(refundOnly, "PAYMENT_REFUNDED");

        assertThat(listed(evented)).isTrue();
        assertThat(run(evented)).isEqualTo(BackfillOutcome.Result.PAYMENT_EVENT);
        assertThat(fx.events(evented)).isZero();
        assertThat(run(refundOnly)).isEqualTo(BackfillOutcome.Result.RECORDED);
    }

    @Test
    void attributionUsesSnapshotThenLinkAndNeverGuesses() {
        long otherHost = BackfillFixture.host(jdbc);
        long snapshot = fx.canceled(BEFORE_T).snapshot(fx.accommodationId, otherHost).create();
        jdbc.update("INSERT INTO accommodation (name, location) VALUES ('u7-nohost', 'seoul')");
        long orphanAccommodation = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        long noHost = fx.canceled(BEFORE_T).roomType(BackfillFixture.roomType(jdbc, orphanAccommodation)).create();
        long noAccommodation = fx.canceled(BEFORE_T).roomType(BackfillFixture.roomType(jdbc, null)).create();
        long noRoomType = fx.canceled(BEFORE_T).roomType(null).create();
        long half = fx.canceled(BEFORE_T).snapshot(fx.accommodationId, null).create();
        for (long id : new long[]{snapshot, noHost, noAccommodation, noRoomType, half}) {
            assertThat(run(id)).isEqualTo(BackfillOutcome.Result.RECORDED);
        }
        assertThat(fx.payload(snapshot, "attribution.hostId")).isEqualTo(String.valueOf(otherHost));
        assertThat(fx.payload(noHost, "attribution.accommodationId")).isEqualTo(String.valueOf(orphanAccommodation));
        for (long id : new long[]{noHost, noAccommodation, noRoomType, half}) {
            assertThat(fx.judged(id)).isEqualTo("NEEDS_REVIEW|[\"MISSING_HOST_LINK\"]");
            assertThat(fx.payload(id, "attribution.hostId")).isEqualTo("null");
        }
    }

    @Test
    void secondCallRecordsNothingAndSourceRowsNeverChange() {
        long completed = fx.legacy().create();
        long canceled = fx.canceled(AFTER_T).create();
        long mismatched = fx.legacy().status("CANCELED").amount(1).create();
        List<String> before = fx.rows();
        for (long id : new long[]{completed, canceled, mismatched}) {
            assertThat(run(id)).isEqualTo(BackfillOutcome.Result.RECORDED);
            assertThat(run(id)).isEqualTo(BackfillOutcome.Result.ALREADY);
            assertThat(fx.events(id)).isEqualTo(1);
        }
        assertThat(fx.rows()).isEqualTo(before);
        assertThat(fx.judged(mismatched))
                .isEqualTo("NEEDS_REVIEW|[\"STATUS_MISMATCH\", \"CANCEL_UNCERTAIN\", \"AMOUNT_MISMATCH\"]");
    }
}
