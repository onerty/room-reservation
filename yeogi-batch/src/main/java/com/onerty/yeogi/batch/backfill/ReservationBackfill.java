package com.onerty.yeogi.batch.backfill;

import com.onerty.yeogi.common.reservation.LockWaitScope;
import com.onerty.yeogi.common.room.Accommodation;
import com.onerty.yeogi.common.room.Payment;
import com.onerty.yeogi.common.room.PaymentCancel;
import com.onerty.yeogi.common.room.Reservation;
import com.onerty.yeogi.common.room.RoomType;
import com.onerty.yeogi.common.settlement.outbox.AggregateType;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventReader;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventRecorder;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventType;
import com.onerty.yeogi.common.user.Host;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 예약 한 건의 초기 반영(U7 functional-spec 2.2, reliability-design 1절).
 *
 * <ul>
 *   <li>호출할 때마다 새 트랜잭션(REQUIRES_NEW, READ COMMITTED)을 열고 예약 행만 배타 잠금으로 읽습니다(대기 3초).
 *       첫 잠금이 U5 결제·취소, U6 만료와 같습니다.</li>
 *   <li>잠근 뒤 사건 유무와 대상 조건을 다시 봅니다. 두 실행이 겹쳐도 사건은 한 건입니다(BR1.4).</li>
 *   <li>사건 기록이 유일하고 마지막인 쓰기입니다. 그 전의 실패는 아웃박스 순번을 쓰지 않습니다(NFR7.84).</li>
 * </ul>
 */
@Component
public class ReservationBackfill {

    static final int LOCK_WAIT_SECONDS = 3;

    private final TransactionTemplate transaction;
    private final SettlementEventRecorder recorder;
    private final SettlementEventReader events;
    private final LockWaitScope lockWait;
    private final Clock clock;

    @PersistenceContext
    private EntityManager entityManager;

    public ReservationBackfill(PlatformTransactionManager transactionManager, SettlementEventRecorder recorder,
                               SettlementEventReader events, LockWaitScope lockWait, Clock clock) {
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.recorder = recorder;
        this.events = events;
        this.lockWait = lockWait;
        this.clock = clock;
    }

    /**
     * @throws RuntimeException 잠금 대기 초과·교착·저장 실패 등. 트랜잭션은 이미 되돌아간 상태입니다
     */
    BackfillOutcome backfillOne(long reservationId, BackfillWindow window) {
        return transaction.execute(status -> {
            RuntimeException failure = null;
            try {
                lockWait.set(entityManager, LOCK_WAIT_SECONDS);
                return backfill(reservationId, window);
            } catch (RuntimeException error) {
                failure = error;
                throw error;
            } finally {
                lockWait.restore(entityManager, failure);
            }
        });
    }

    private BackfillOutcome backfill(long reservationId, BackfillWindow window) {
        Reservation reservation = entityManager
                .createQuery("SELECT r FROM Reservation r WHERE r.id = :id", Reservation.class)
                .setParameter("id", reservationId)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getResultStream().findFirst().orElse(null);
        if (reservation == null) {
            return BackfillOutcome.of(BackfillOutcome.Result.NOT_TARGET);
        }
        if (hasEvent(AggregateType.RESERVATION, reservationId, SettlementEventType.SETTLEMENT_BACKFILLED)) {
            return BackfillOutcome.of(BackfillOutcome.Result.ALREADY);
        }
        Payment payment = reservation.getPayment();
        if (!isTarget(reservation, payment, window)) {
            return BackfillOutcome.of(BackfillOutcome.Result.NOT_TARGET);
        }
        if (hasEvent(AggregateType.PAYMENT, payment.getId(), SettlementEventType.PAYMENT_COMPLETED)) {
            return BackfillOutcome.of(BackfillOutcome.Result.PAYMENT_EVENT);
        }
        BackfillRestorer.Restored restored = BackfillRestorer.restore(source(reservation, payment), window.startedAt());
        recorder.record(SettlementEventType.SETTLEMENT_BACKFILLED, AggregateType.RESERVATION, reservationId,
                clock.instant().truncatedTo(ChronoUnit.MICROS), restored.payload());
        return new BackfillOutcome(BackfillOutcome.Result.RECORDED, restored);
    }

    private static boolean isTarget(Reservation reservation, Payment payment, BackfillWindow window) {
        return payment != null && BackfillTargetQuery.TARGET_STATUSES.contains(payment.getStatus())
                && payment.getPaidAt() != null && BackfillWindow.instant(payment.getPaidAt()).isBefore(window.startedAt())
                && reservation.getCheckOut() != null && !reservation.getCheckOut().isBefore(window.firstDay());
    }

    private boolean hasEvent(AggregateType aggregateType, long aggregateId, SettlementEventType type) {
        return events.findByAggregate(aggregateType, aggregateId).stream().anyMatch(event -> event.eventType() == type);
    }

    private BackfillSource source(Reservation reservation, Payment payment) {
        RoomType roomType = reservation.getRoomType();
        Accommodation linked = roomType == null ? null : roomType.getAccommodation();
        Host linkedHost = linked == null ? null : linked.getHost();
        return new BackfillSource(reservation.getId(), reservation.getStatus(), reservation.getCancelType(),
                reservation.getCheckOut(), reservation.getTotalPrice(), payment.getId(), payment.getStatus(), payment.getAmount(),
                BackfillWindow.instant(payment.getPaidAt()),
                reservation.getAccommodation() == null ? null : reservation.getAccommodation().getId(),
                reservation.getHost() == null ? null : reservation.getHost().getId(),
                linked == null ? null : linked.getId(), linkedHost == null ? null : linkedHost.getId(),
                refunds(payment));
    }

    private List<BackfillSource.Refund> refunds(Payment payment) {
        return entityManager.createQuery("SELECT c FROM PaymentCancel c WHERE c.payment.id = :id ORDER BY c.id", PaymentCancel.class)
                .setParameter("id", payment.getId())
                .getResultStream()
                .map(cancel -> new BackfillSource.Refund(cancel.getRefundAmount(),
                        cancel.getCanceledAt() == null ? null : BackfillWindow.instant(cancel.getCanceledAt())))
                .toList();
    }
}
