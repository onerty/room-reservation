package com.onerty.yeogi.common.reservation;

import com.onerty.yeogi.common.room.Reservation;
import com.onerty.yeogi.common.room.enums.CancelType;
import com.onerty.yeogi.common.room.enums.ReservationStatus;
import com.onerty.yeogi.common.room.enums.ReservationStatusCause;
import com.onerty.yeogi.common.settlement.outbox.AggregateType;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventRecorder;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventType;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * 예약 상태 전이와 상태 변경 사건(U4 BR2.1, BR4.1~BR4.4, 계약 C2 ReservationStatusChanged).
 *
 * <ul>
 *   <li>허용 전이: (없음)→PENDING [CREATED], PENDING→RESERVED [PAID], RESERVED→CANCELED [CUSTOMER_CANCEL],
 *       PENDING→CANCELED [UNPAID_EXPIRED]. 그 밖에는 {@link IllegalReservationTransitionException}이고 아무것도 바꾸지 않습니다.</li>
 *   <li>호출한 쪽 트랜잭션 안에서만 씁니다(MANDATORY). 상태 저장과 사건 기록은 같은 커밋입니다.</li>
 *   <li>생성은 U4 예약 생성이, 결제 완료·고객 취소는 U5가, 미결제 만료는 U6이 부릅니다. 예약의 {@code @Version}이 함께
 *       올라가므로 만료와 결제가 겹치면 나중 쪽이 낙관적 잠금 충돌로 실패합니다(ADR-010).</li>
 * </ul>
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class ReservationLifecycle {

    private final ReservationInventory inventory;
    private final SettlementEventRecorder recorder;
    private final Clock clock;

    public ReservationLifecycle(ReservationInventory inventory, SettlementEventRecorder recorder, ObjectProvider<Clock> clock) {
        this.inventory = inventory;
        this.recorder = recorder;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    /** 새로 저장한 PENDING 예약의 생성 사건을 기록합니다. */
    public void recordCreated(Reservation reservation) {
        if (reservation.getId() == null || reservation.getStatus() != ReservationStatus.PENDING) {
            throw new IllegalReservationTransitionException(null, reservation.getStatus(), ReservationStatusCause.CREATED);
        }
        record(reservation, null, ReservationStatusCause.CREATED);
    }

    /** 결제 완료: PENDING → RESERVED (U5). */
    public void markPaid(Reservation reservation) {
        move(reservation, ReservationStatus.PENDING, ReservationStatus.RESERVED, ReservationStatusCause.PAID, null);
    }

    /** 결제 후 고객 취소: RESERVED → CANCELED, 객실 해제·재고 반환 (U5). */
    public void cancelByCustomer(Reservation reservation) {
        move(reservation, ReservationStatus.RESERVED, ReservationStatus.CANCELED, ReservationStatusCause.CUSTOMER_CANCEL,
                CancelType.CUSTOMER_CANCEL);
    }

    /** 미결제 만료: PENDING → CANCELED, 객실 해제·재고 반환 (U6). */
    public void expireUnpaid(Reservation reservation) {
        move(reservation, ReservationStatus.PENDING, ReservationStatus.CANCELED, ReservationStatusCause.UNPAID_EXPIRED,
                CancelType.UNPAID_EXPIRED);
    }

    private void move(Reservation reservation, ReservationStatus from, ReservationStatus to, ReservationStatusCause cause,
                      CancelType cancelType) {
        ReservationStatus current = reservation.getStatus();
        if (current != from || reservation.getId() == null) {
            throw new IllegalReservationTransitionException(current, to, cause);
        }
        if (cancelType != null) {
            inventory.release(reservation);
            reservation.setCancelType(cancelType);
        }
        reservation.setStatus(to);
        record(reservation, current, cause);
    }

    private void record(Reservation reservation, ReservationStatus previous, ReservationStatusCause cause) {
        recorder.record(SettlementEventType.RESERVATION_STATUS_CHANGED, AggregateType.RESERVATION, reservation.getId(),
                clock.instant(), new ReservationStatusChangedPayload(reservation.getId(),
                        previous == null ? null : previous.name(), reservation.getStatus().name(), cause.name()));
    }
}
