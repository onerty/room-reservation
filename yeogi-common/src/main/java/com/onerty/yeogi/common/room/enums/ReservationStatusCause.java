package com.onerty.yeogi.common.room.enums;

/** 예약 상태 변경 원인(U4 BR4.1). 계약 C2 ReservationStatusChanged의 cause 값과 같은 문자열입니다. */
public enum ReservationStatusCause {
    CREATED,
    PAID,
    CUSTOMER_CANCEL,
    UNPAID_EXPIRED
}
