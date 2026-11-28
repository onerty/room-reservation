package com.onerty.yeogi.common.settlement.outbox;

/** 사건이 가리키는 집합체 유형(계약 C1, BR1.3). DB 검사 제약과 같은 값입니다. */
public enum AggregateType {
    RESERVATION,
    PAYMENT
}
