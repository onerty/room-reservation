package com.onerty.yeogi.batch.backfill;

import com.onerty.yeogi.common.room.enums.CancelType;
import com.onerty.yeogi.common.room.enums.PaymentStatus;
import com.onerty.yeogi.common.room.enums.ReservationStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 판정에 쓰는 원천 값 묶음. 잠근 트랜잭션에서 읽어 {@link BackfillRestorer}에 넘깁니다.
 *
 * @param snapshotAccommodationId 예약 시점 스냅샷(U4 V5). 없으면 null
 * @param linkedAccommodationId   예약 → 객실 유형 → 숙소 연결. 끊기면 null
 * @param linkedHostId            연결된 숙소의 호스트. 끊기면 null
 * @param refunds                 결제의 모든 환불 기록(T 전후 모두)
 */
record BackfillSource(long reservationId, ReservationStatus reservationStatus, CancelType cancelType, LocalDate checkOut,
                      int totalPrice, long paymentId, PaymentStatus paymentStatus, int amount, Instant paidAt,
                      Long snapshotAccommodationId, Long snapshotHostId, Long linkedAccommodationId, Long linkedHostId,
                      List<Refund> refunds) {

    /** {@code canceledAt}은 없을 수 있습니다. */
    record Refund(int amount, Instant canceledAt) {
    }
}
