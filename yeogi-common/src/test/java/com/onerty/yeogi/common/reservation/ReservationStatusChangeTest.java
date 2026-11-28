package com.onerty.yeogi.common.reservation;

import com.onerty.yeogi.common.room.Reservation;
import com.onerty.yeogi.common.room.RoomType;
import com.onerty.yeogi.common.room.enums.CancelType;
import com.onerty.yeogi.common.room.enums.ReservationStatus;
import com.onerty.yeogi.common.settlement.outbox.AggregateType;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventRecorder;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** 상태 전이 규칙과 사건 본문(U4 BR2.1, BR4.1, BR4.2, NFR7.12). 재고·기록은 대역으로 DB 없이 실행합니다. */
class ReservationStatusChangeTest {

    static final Instant NOW = Instant.parse("2026-11-30T03:00:00Z");

    private ReservationInventory inventory;
    private SettlementEventRecorder recorder;
    private ReservationLifecycle lifecycle;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        inventory = mock(ReservationInventory.class);
        recorder = mock(SettlementEventRecorder.class);
        ObjectProvider<Clock> clock = mock(ObjectProvider.class);
        when(clock.getIfAvailable(any())).thenReturn(Clock.fixed(NOW, ZoneOffset.UTC));
        lifecycle = new ReservationLifecycle(inventory, recorder, clock);
    }

    private static Reservation reservation(ReservationStatus status) {
        RoomType roomType = new RoomType();
        roomType.setId(3L);
        return Reservation.builder().id(41L).status(status).roomType(roomType)
                .checkIn(LocalDate.of(2026, 12, 1)).checkOut(LocalDate.of(2026, 12, 3)).build();
    }

    private ReservationStatusChangedPayload recorded() {
        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(recorder).record(eq(SettlementEventType.RESERVATION_STATUS_CHANGED), eq(AggregateType.RESERVATION), eq(41L),
                eq(NOW), payload.capture());
        return (ReservationStatusChangedPayload) payload.getValue();
    }

    @Test
    void allowedTransitionsSetStatusCancelTypeAndRecordOneEvent() {
        record Case(ReservationStatus from, Consumer<Reservation> call, ReservationStatus to, CancelType type, String cause,
                    boolean releases) {
        }
        for (Case c : new Case[]{
                new Case(ReservationStatus.PENDING, lifecycle::markPaid, ReservationStatus.RESERVED, null, "PAID", false),
                new Case(ReservationStatus.RESERVED, lifecycle::cancelByCustomer, ReservationStatus.CANCELED,
                        CancelType.CUSTOMER_CANCEL, "CUSTOMER_CANCEL", true),
                new Case(ReservationStatus.PENDING, lifecycle::expireUnpaid, ReservationStatus.CANCELED,
                        CancelType.UNPAID_EXPIRED, "UNPAID_EXPIRED", true)}) {
            clearInvocations(recorder, inventory);
            Reservation reservation = reservation(c.from());
            c.call().accept(reservation);
            assertThat(reservation.getStatus()).isEqualTo(c.to());
            assertThat(reservation.getCancelType()).isEqualTo(c.type());
            assertThat(recorded()).isEqualTo(new ReservationStatusChangedPayload(41L, c.from().name(), c.to().name(), c.cause()));
            verify(inventory, times(c.releases() ? 1 : 0)).release(reservation);
        }
    }

    @Test
    void createdEventHasNullPreviousStatus() {
        lifecycle.recordCreated(reservation(ReservationStatus.PENDING));
        assertThat(recorded()).isEqualTo(new ReservationStatusChangedPayload(41L, null, "PENDING", "CREATED"));
    }

    @Test
    void disallowedTransitionsChangeNothing() {
        Consumer<Reservation>[] calls = new Consumer[]{
                (Consumer<Reservation>) lifecycle::markPaid, (Consumer<Reservation>) lifecycle::cancelByCustomer,
                (Consumer<Reservation>) lifecycle::expireUnpaid};
        ReservationStatus[][] wrongFrom = {
                {ReservationStatus.RESERVED, ReservationStatus.CANCELED},
                {ReservationStatus.PENDING, ReservationStatus.CANCELED},
                {ReservationStatus.RESERVED, ReservationStatus.CANCELED}};
        for (int i = 0; i < calls.length; i++) {
            for (ReservationStatus from : wrongFrom[i]) {
                Reservation reservation = reservation(from);
                Consumer<Reservation> call = calls[i];
                assertThatThrownBy(() -> call.accept(reservation)).isInstanceOf(IllegalReservationTransitionException.class);
                assertThat(reservation.getStatus()).isEqualTo(from);
                assertThat(reservation.getCancelType()).isNull();
            }
        }
        assertThatThrownBy(() -> lifecycle.recordCreated(reservation(ReservationStatus.RESERVED)))
                .isInstanceOfSatisfying(IllegalReservationTransitionException.class, e -> {
                    assertThat(e.current()).isNull();
                    assertThat(e.transitionCause()).isEqualTo(com.onerty.yeogi.common.room.enums.ReservationStatusCause.CREATED);
                });
        verifyNoInteractions(recorder, inventory);
    }

    @Test
    void payloadSerializesToExactlyFourContractFields() throws Exception {
        String json = new ObjectMapper().writeValueAsString(new ReservationStatusChangedPayload(41L, null, "PENDING", "CREATED"));
        assertThat(new ObjectMapper().readTree(json).properties()).extracting(java.util.Map.Entry::getKey)
                .containsExactlyInAnyOrder("reservationId", "previousStatus", "newStatus", "cause");
        assertThat(json).contains("\"previousStatus\":null");
    }
}
