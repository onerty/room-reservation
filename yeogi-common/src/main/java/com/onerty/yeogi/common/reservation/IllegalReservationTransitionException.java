package com.onerty.yeogi.common.reservation;

import com.onerty.yeogi.common.room.enums.ReservationStatus;
import com.onerty.yeogi.common.room.enums.ReservationStatusCause;

/** 허용되지 않은 예약 상태 전이(U4 BR4.1). 런타임 예외라 호출한 쪽 트랜잭션이 롤백됩니다. */
public class IllegalReservationTransitionException extends IllegalStateException {

    private final ReservationStatus current;
    private final ReservationStatusCause cause;

    public IllegalReservationTransitionException(ReservationStatus current, ReservationStatus target,
                                                 ReservationStatusCause cause) {
        super("reservation transition " + current + " -> " + target + " (" + cause + ") is not allowed");
        this.current = current;
        this.cause = cause;
    }

    public ReservationStatus current() {
        return current;
    }

    public ReservationStatusCause transitionCause() {
        return cause;
    }
}
