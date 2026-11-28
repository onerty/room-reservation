package com.onerty.yeogi.common.room.enums;

/** 예약 취소 원인(U4 BR2.1, FR3.1). 예약이 CANCELED로 바뀔 때만 정해집니다. 저장 문자열은 상수 이름입니다. */
public enum CancelType {
    CUSTOMER_CANCEL,
    UNPAID_EXPIRED
}
