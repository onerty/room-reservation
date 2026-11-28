package com.onerty.yeogi.common.reservation;

/**
 * 예약 한 건 만료의 결과(U6 BR2). 실패는 결과가 아니라 예외로 올라갑니다.
 *
 * @param paymentId EXPIRED이면 연결된 이전 PENDING 결제 ID(없으면 null), NEEDS_REVIEW이면 연결된 확정 결제 ID
 */
public record ExpiryOutcome(Result result, Long paymentId) {

    public enum Result {
        /** 만료함: 예약 CANCELED(UNPAID_EXPIRED), 객실·재고 반환, 사건 2건. */
        EXPIRED,
        /** 예약이 없거나 PENDING이 아님(결제가 먼저 커밋됨, 이미 만료됨). */
        NOT_PENDING,
        /** 잠근 뒤 다시 보니 기준 시각보다 이르지 않음. */
        NOT_DUE,
        /** 확정 결제(COMPLETED·CANCELED)가 연결된 PENDING 예약. 만료하지 않음(BR2.3). */
        NEEDS_REVIEW
    }

    static ExpiryOutcome of(Result result) {
        return new ExpiryOutcome(result, null);
    }
}
