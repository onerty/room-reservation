package com.onerty.yeogi.batch.backfill;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.onerty.yeogi.common.room.enums.CancelType;
import com.onerty.yeogi.common.room.enums.PaymentStatus;
import com.onerty.yeogi.common.room.enums.ReservationStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static com.onerty.yeogi.batch.backfill.BackfillIssue.AMOUNT_MISMATCH;
import static com.onerty.yeogi.batch.backfill.BackfillIssue.CANCEL_UNCERTAIN;
import static com.onerty.yeogi.batch.backfill.BackfillIssue.MISSING_HOST_LINK;
import static com.onerty.yeogi.batch.backfill.BackfillIssue.STATUS_MISMATCH;
import static org.assertj.core.api.Assertions.assertThat;

/** 초기 반영 판정(U7 functional-spec 4절, BR2~BR4, NFR7.79, NFR7.81, NFR7.89). 스프링·DB 없이 확인합니다. */
class BackfillRestorerTest {

    private static final Instant T = Instant.parse("2020-06-15T00:00:00Z");
    private static final Instant PAID = Instant.parse("2020-05-10T03:00:00Z");
    private static final Instant BEFORE = T.minusMillis(1);

    private ReservationStatus reservationStatus = ReservationStatus.CANCELED;
    private CancelType cancelType;
    private PaymentStatus paymentStatus = PaymentStatus.CANCELED;
    private int total = 100_000;
    private int amount = 100_000;
    private Long snapshotAccommodation = 11L;
    private Long snapshotHost = 21L;
    private Long linkedAccommodation = 12L;
    private Long linkedHost = 22L;
    private List<BackfillSource.Refund> refunds = new ArrayList<>(List.of(new BackfillSource.Refund(100_000, BEFORE)));

    private BackfillRestorer.Restored restore() {
        return BackfillRestorer.restore(new BackfillSource(1L, reservationStatus, cancelType, LocalDate.of(2020, 7, 10), total, 5L,
                paymentStatus, amount, PAID, snapshotAccommodation, snapshotHost, linkedAccommodation, linkedHost, refunds), T);
    }

    private void completed() {
        reservationStatus = ReservationStatus.RESERVED;
        paymentStatus = PaymentStatus.COMPLETED;
        refunds = List.of();
    }

    @Test
    void recordedCancelBeforeStartIsConfirmedWithTheRefundSum() {
        refunds = List.of(new BackfillSource.Refund(60_000, BEFORE), new BackfillSource.Refund(30_000, BEFORE),
                new BackfillSource.Refund(10_000, T));
        SettlementBackfilledPayload payload = restore().payload();
        assertThat(restore().confirmed()).isTrue();
        assertThat(payload).isEqualTo(new SettlementBackfilledPayload(1L, LocalDate.of(2020, 7, 10), 5L, 100_000, PAID, true, 90_000,
                new SettlementBackfilledPayload.Attribution("CONFIRMED", 11L, 21L, List.of())));
    }

    @Test
    void cancelAfterStartIsConfirmedAsNotCanceledWithoutRefund() {
        refunds = List.of(new BackfillSource.Refund(100_000, T));
        assertThat(restore().issues()).isEmpty();
        assertThat(restore().payload().canceled()).isFalse();
        assertThat(restore().payload().backfilledRefundAmount()).isZero();
    }

    @Test
    void completedPaymentNeedsReviewAndKeepsAmountAndAttributionAsProposal() {
        completed();
        BackfillRestorer.Restored restored = restore();
        assertThat(restored.issues()).containsExactly(CANCEL_UNCERTAIN);
        assertThat(restored.payload()).isEqualTo(new SettlementBackfilledPayload(1L, LocalDate.of(2020, 7, 10), 5L, 100_000, PAID,
                null, null, new SettlementBackfilledPayload.Attribution("NEEDS_REVIEW", 11L, 21L, List.of("CANCEL_UNCERTAIN"))));
    }

    @Test
    void completedPaymentWithRefundRowsStillNeedsReview() {
        completed();
        refunds = List.of(new BackfillSource.Refund(100_000, BEFORE));
        assertThat(restore().issues()).containsExactly(CANCEL_UNCERTAIN);
        assertThat(restore().payload().backfilledRefundAmount()).isNull();
    }

    /** 사람 결정 Q3 A: COMPLETED는 어떤 조합에서도 CONFIRMED가 아닙니다(NFR7.89). */
    @ParameterizedTest
    @EnumSource(ReservationStatus.class)
    void completedPaymentIsNeverConfirmed(ReservationStatus status) {
        for (List<BackfillSource.Refund> rows : List.of(List.<BackfillSource.Refund>of(),
                List.of(new BackfillSource.Refund(100_000, BEFORE)), List.of(new BackfillSource.Refund(100_000, T)))) {
            for (boolean snapshot : new boolean[]{true, false}) {
                for (CancelType type : new CancelType[]{null, CancelType.CUSTOMER_CANCEL, CancelType.UNPAID_EXPIRED}) {
                    reservationStatus = status;
                    paymentStatus = PaymentStatus.COMPLETED;
                    refunds = rows;
                    cancelType = type;
                    snapshotAccommodation = snapshot ? 11L : null;
                    snapshotHost = snapshot ? 21L : null;
                    assertThat(restore().confirmed()).isFalse();
                    assertThat(restore().issues()).contains(CANCEL_UNCERTAIN);
                    assertThat(restore().payload().canceled()).isNull();
                }
            }
        }
    }

    @Test
    void canceledPaymentWithoutAnyRefundRowNeedsReview() {
        refunds = List.of();
        assertThat(restore().issues()).containsExactly(CANCEL_UNCERTAIN);
        assertThat(restore().payload().amount()).isEqualTo(100_000);
    }

    @Test
    void refundRowWithoutTimeNeedsReview() {
        refunds = List.of(new BackfillSource.Refund(50_000, BEFORE), new BackfillSource.Refund(50_000, null));
        assertThat(restore().issues()).containsExactly(CANCEL_UNCERTAIN);
        assertThat(restore().payload().backfilledRefundAmount()).isNull();
    }

    @Test
    void mismatchedStatusesNeedReviewAndLeaveOnlyCanceledUnknown() {
        reservationStatus = ReservationStatus.RESERVED;
        assertThat(restore().issues()).containsExactly(STATUS_MISMATCH);
        assertThat(restore().payload().canceled()).isNull();
        assertThat(restore().payload().backfilledRefundAmount()).isEqualTo(100_000);
        reservationStatus = ReservationStatus.CANCELED;
        cancelType = CancelType.UNPAID_EXPIRED;
        assertThat(restore().issues()).containsExactly(STATUS_MISMATCH);
        cancelType = CancelType.CUSTOMER_CANCEL;
        assertThat(restore().issues()).isEmpty();
    }

    @Test
    void amountProblemsNeedReviewWithoutAmountAndRefund() {
        total = 99_999;
        assertThat(restore().issues()).containsExactly(AMOUNT_MISMATCH);
        assertThat(restore().payload().amount()).isNull();
        assertThat(restore().payload().backfilledRefundAmount()).isNull();
        assertThat(restore().payload().canceled()).isTrue();
        total = 100_000;
        refunds = List.of(new BackfillSource.Refund(100_001, BEFORE));
        assertThat(restore().issues()).containsExactly(AMOUNT_MISMATCH);
        refunds = List.of(new BackfillSource.Refund(100_000, BEFORE), new BackfillSource.Refund(0, BEFORE));
        assertThat(restore().issues()).containsExactly(AMOUNT_MISMATCH);
        total = -1;
        amount = -1;
        refunds = List.of(new BackfillSource.Refund(1, BEFORE));
        assertThat(restore().issues()).containsExactly(AMOUNT_MISMATCH);
    }

    @Test
    void refundSumIsSixtyFourBitAndTheLargestAmountFits() {
        total = Integer.MAX_VALUE;
        amount = Integer.MAX_VALUE;
        refunds = List.of(new BackfillSource.Refund(Integer.MAX_VALUE, BEFORE));
        assertThat(restore().payload().backfilledRefundAmount()).isEqualTo(Integer.MAX_VALUE);
        refunds = List.of(new BackfillSource.Refund(Integer.MAX_VALUE, BEFORE), new BackfillSource.Refund(Integer.MAX_VALUE, BEFORE));
        assertThat(restore().issues()).containsExactly(AMOUNT_MISMATCH);
    }

    @Test
    void snapshotWinsOverTheCurrentLink() {
        assertThat(restore().attributionSource()).isEqualTo(AttributionSource.SNAPSHOT);
        assertThat(restore().payload().attribution().hostId()).isEqualTo(21L);
    }

    @Test
    void missingSnapshotIsRestoredFromTheLink() {
        snapshotAccommodation = null;
        snapshotHost = null;
        assertThat(restore().attributionSource()).isEqualTo(AttributionSource.RESTORED);
        assertThat(restore().payload().attribution())
                .isEqualTo(new SettlementBackfilledPayload.Attribution("CONFIRMED", 12L, 22L, List.of()));
    }

    @Test
    void brokenLinkKeepsOnlyTheKnownAccommodation() {
        snapshotAccommodation = null;
        snapshotHost = null;
        linkedHost = null;
        assertThat(restore().issues()).containsExactly(MISSING_HOST_LINK);
        assertThat(restore().attributionSource()).isEqualTo(AttributionSource.UNATTRIBUTED);
        assertThat(restore().payload().attribution().accommodationId()).isEqualTo(12L);
        assertThat(restore().payload().attribution().hostId()).isNull();
        linkedAccommodation = null;
        assertThat(restore().payload().attribution().accommodationId()).isNull();
    }

    @Test
    void halfSnapshotIsNotFilledFromTheLink() {
        snapshotHost = null;
        assertThat(restore().issues()).containsExactly(MISSING_HOST_LINK);
        assertThat(restore().payload().attribution().accommodationId()).isEqualTo(11L);
        assertThat(restore().payload().attribution().hostId()).isNull();
        snapshotHost = 21L;
        snapshotAccommodation = null;
        assertThat(restore().payload().attribution().accommodationId()).isNull();
        assertThat(restore().payload().attribution().hostId()).isNull();
    }

    @Test
    void everyMatchingIssueIsReported() {
        reservationStatus = ReservationStatus.PENDING;
        paymentStatus = PaymentStatus.COMPLETED;
        total = 1;
        snapshotHost = null;
        assertThat(restore().payload().attribution().issues())
                .containsExactly("MISSING_HOST_LINK", "STATUS_MISMATCH", "CANCEL_UNCERTAIN", "AMOUNT_MISMATCH");
    }

    @Test
    void payloadHasOnlyTheContractFields() throws Exception {
        JsonNode tree = new ObjectMapper().registerModule(new JavaTimeModule()).valueToTree(restore().payload());
        List<String> fields = new ArrayList<>();
        tree.fieldNames().forEachRemaining(fields::add);
        assertThat(fields).containsExactlyInAnyOrder("reservationId", "checkOutDate", "paymentId", "amount", "paidAt", "canceled",
                "backfilledRefundAmount", "attribution");
        List<String> attribution = new ArrayList<>();
        tree.get("attribution").fieldNames().forEachRemaining(attribution::add);
        assertThat(attribution).containsExactlyInAnyOrder("status", "accommodationId", "hostId", "issues");
    }
}
