package com.onerty.yeogi.batch.backfill;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 계약 C2 SettlementBackfilled 본문(봉투 필드 제외, U7 entities.md). 확실하지 않은 값만 null입니다(BR4.2).
 * 회원·연락처 정보는 넣지 않습니다(NFR7.79).
 */
public record SettlementBackfilledPayload(long reservationId, LocalDate checkOutDate, Long paymentId, Integer amount,
                                          Instant paidAt, Boolean canceled, Integer backfilledRefundAmount,
                                          Attribution attribution) {

    static final String CONFIRMED = "CONFIRMED";
    static final String NEEDS_REVIEW = "NEEDS_REVIEW";

    public record Attribution(String status, Long accommodationId, Long hostId, List<String> issues) {
    }
}
