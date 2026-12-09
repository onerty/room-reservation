package com.onerty.yeogi.batch.backfill;

import com.onerty.yeogi.common.room.enums.CancelType;
import com.onerty.yeogi.common.room.enums.PaymentStatus;
import com.onerty.yeogi.common.room.enums.ReservationStatus;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 초기 반영 판정(U7 BR2~BR4). DB를 모르는 순수 로직입니다.
 *
 * <p>결제가 COMPLETED인 대상은 항상 CANCEL_UNCERTAIN입니다. U5 이전의 취소는 저장되지 않아 정상 예약과 구분할 수 없기
 * 때문입니다(사람 결정 Q3 A, 갭 B1). 그래서 COMPLETED는 CONFIRMED가 될 수 없습니다(NFR7.89).</p>
 */
final class BackfillRestorer {

    record Restored(SettlementBackfilledPayload payload, Set<BackfillIssue> issues, AttributionSource attributionSource) {

        boolean confirmed() {
            return issues.isEmpty();
        }
    }

    private record Attributed(Long accommodationId, Long hostId, AttributionSource source) {
    }

    private BackfillRestorer() {
    }

    static Restored restore(BackfillSource source, Instant startedAt) {
        Attributed attributed = attribute(source);
        Set<BackfillIssue> issues = EnumSet.noneOf(BackfillIssue.class);
        if (attributed.source() == AttributionSource.UNATTRIBUTED) {
            issues.add(BackfillIssue.MISSING_HOST_LINK);
        }
        if (statusMismatch(source)) {
            issues.add(BackfillIssue.STATUS_MISMATCH);
        }
        if (cancelUncertain(source)) {
            issues.add(BackfillIssue.CANCEL_UNCERTAIN);
        }
        if (amountMismatch(source)) {
            issues.add(BackfillIssue.AMOUNT_MISMATCH);
        }

        boolean amountKnown = !issues.contains(BackfillIssue.AMOUNT_MISMATCH);
        boolean cancelKnown = !issues.contains(BackfillIssue.CANCEL_UNCERTAIN);
        boolean statusKnown = !issues.contains(BackfillIssue.STATUS_MISMATCH);
        Integer refunded = amountKnown && cancelKnown ? Math.toIntExact(refundedBefore(source, startedAt)) : null;
        Boolean canceled = cancelKnown && statusKnown ? canceledBefore(source, startedAt) : null;
        SettlementBackfilledPayload payload = new SettlementBackfilledPayload(source.reservationId(), source.checkOut(),
                source.paymentId(), amountKnown ? source.amount() : null, source.paidAt(), canceled, refunded,
                new SettlementBackfilledPayload.Attribution(
                        issues.isEmpty() ? SettlementBackfilledPayload.CONFIRMED : SettlementBackfilledPayload.NEEDS_REVIEW,
                        attributed.accommodationId(), attributed.hostId(), issues.stream().map(Enum::name).toList()));
        return new Restored(payload, issues, attributed.source());
    }

    /** BR2: 스냅샷이 둘 다 있으면 스냅샷, 둘 다 없으면 연결. 한쪽만 있으면 나머지를 현재 연결로 채우지 않습니다. */
    private static Attributed attribute(BackfillSource source) {
        Long accommodationId = source.snapshotAccommodationId();
        Long hostId = source.snapshotHostId();
        if (accommodationId != null && hostId != null) {
            return new Attributed(accommodationId, hostId, AttributionSource.SNAPSHOT);
        }
        if (accommodationId != null || hostId != null) {
            return new Attributed(accommodationId, null, AttributionSource.UNATTRIBUTED);
        }
        if (source.linkedAccommodationId() != null && source.linkedHostId() != null) {
            return new Attributed(source.linkedAccommodationId(), source.linkedHostId(), AttributionSource.RESTORED);
        }
        return new Attributed(source.linkedAccommodationId(), null, AttributionSource.UNATTRIBUTED);
    }

    /** BR3.2: (RESERVED, COMPLETED)와 (CANCELED, CANCELED, 미결제 만료가 아님)만 맞습니다. */
    private static boolean statusMismatch(BackfillSource source) {
        if (source.paymentStatus() == PaymentStatus.COMPLETED) {
            return source.reservationStatus() != ReservationStatus.RESERVED;
        }
        return source.reservationStatus() != ReservationStatus.CANCELED || source.cancelType() == CancelType.UNPAID_EXPIRED;
    }

    /** BR3.3(Q3 A). "환불 기록 없음"은 T 전후를 가리지 않고 한 건도 없다는 뜻입니다. */
    private static boolean cancelUncertain(BackfillSource source) {
        List<BackfillSource.Refund> refunds = source.refunds();
        return source.paymentStatus() == PaymentStatus.COMPLETED
                || refunds.isEmpty()
                || refunds.stream().anyMatch(refund -> refund.canceledAt() == null);
    }

    /** BR3.4. 합은 64비트입니다(NFR2). */
    private static boolean amountMismatch(BackfillSource source) {
        return source.totalPrice() != source.amount()
                || source.amount() < 0
                || source.refunds().stream().anyMatch(refund -> refund.amount() <= 0)
                || source.refunds().stream().mapToLong(BackfillSource.Refund::amount).sum() > source.amount();
    }

    /** BR3.5: T 전에 취소된 환불만. 취소 시각이 없는 기록은 CANCEL_UNCERTAIN이라 여기 오지 않습니다. */
    private static long refundedBefore(BackfillSource source, Instant startedAt) {
        return source.refunds().stream().filter(refund -> refund.canceledAt().isBefore(startedAt))
                .mapToLong(BackfillSource.Refund::amount).sum();
    }

    private static boolean canceledBefore(BackfillSource source, Instant startedAt) {
        return source.refunds().stream().anyMatch(refund -> refund.canceledAt().isBefore(startedAt));
    }
}
