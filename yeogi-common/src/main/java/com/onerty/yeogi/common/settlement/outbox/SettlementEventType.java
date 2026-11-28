package com.onerty.yeogi.common.settlement.outbox;

/**
 * 정산 사건 유형(계약 C2). 저장 문자열은 열거 상수 이름(UPPER_SNAKE_CASE)과 같습니다(BR1.2).
 *
 * <p>C2의 메시지 이름과 순서대로 대응합니다: PaymentCompleted, PaymentRefunded, ReservationExpired,
 * ReservationStatusChanged, SettlementBackfilled. 유형을 추가할 때는 계약 C2와 함께 바꿉니다(계약 4절).
 */
public enum SettlementEventType {
    PAYMENT_COMPLETED,
    PAYMENT_REFUNDED,
    RESERVATION_EXPIRED,
    RESERVATION_STATUS_CHANGED,
    SETTLEMENT_BACKFILLED;

    /** 표 {@code settlement_event.event_type}에 저장하는 값입니다. */
    public String storedValue() {
        return name();
    }
}
