package com.onerty.yeogi.batch.backfill;

/**
 * 예약 한 건의 처리 결과.
 *
 * @param restored {@link Result#RECORDED}일 때만 있습니다
 */
record BackfillOutcome(Result result, BackfillRestorer.Restored restored) {

    enum Result {
        /** 사건을 기록함 */
        RECORDED,
        /** 이미 초기 반영 사건이 있음(BR1.4) */
        ALREADY,
        /** 결제 완료 사건이 있음(사람 결정 Q2 A) */
        PAYMENT_EVENT,
        /** 잠근 뒤 다시 보니 대상 조건에 맞지 않음(BR1.3) */
        NOT_TARGET
    }

    static BackfillOutcome of(Result result) {
        return new BackfillOutcome(result, null);
    }
}
