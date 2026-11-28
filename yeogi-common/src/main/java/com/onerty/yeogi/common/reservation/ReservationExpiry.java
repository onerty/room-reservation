package com.onerty.yeogi.common.reservation;

import com.onerty.yeogi.common.room.Payment;
import com.onerty.yeogi.common.room.Reservation;
import com.onerty.yeogi.common.room.enums.CancelType;
import com.onerty.yeogi.common.room.enums.PaymentStatus;
import com.onerty.yeogi.common.room.enums.ReservationStatus;
import com.onerty.yeogi.common.settlement.outbox.AggregateType;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventRecorder;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventType;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * 미결제 예약 한 건 만료(U6 functional-spec 3.2, BR2·BR3). 배치(yeogi-batch)와 끝단 간 생산자 시험이 같이 씁니다.
 *
 * <ul>
 *   <li>호출할 때마다 새 트랜잭션(REQUIRES_NEW, READ COMMITTED)을 엽니다. 한 건의 실패는 그 건만 되돌립니다(ADR-010).</li>
 *   <li>예약 행만 배타 잠금으로 읽고(대기 3초) 다시 확인합니다. 잠금 순서는 예약 → 재고 → 객실로 U5 결제·취소와 같습니다.</li>
 *   <li>만료는 U4 {@code expireUnpaid}(상태·취소 유형·객실·재고·상태 변경 사건)와 {@code ReservationExpired} 사건을 같은 커밋으로 남깁니다.</li>
 *   <li>연결된 결제가 PENDING(V7 이전 데이터)이면 결제 행은 바꾸지 않고 환불 기록도 만들지 않습니다(사람 결정 Q1 A).</li>
 *   <li>기준 시각 {@code cutoff}은 엔티티와 같은 JVM 시간대 값입니다(Hibernate가 UTC로 바꿈, U5 방식).</li>
 * </ul>
 */
@Component
public class ReservationExpiry {

    public static final int LOCK_WAIT_SECONDS = 3;

    private final TransactionTemplate transaction;
    private final ReservationLifecycle lifecycle;
    private final SettlementEventRecorder recorder;
    private final LockWaitScope lockWait;
    private final Clock clock;

    @PersistenceContext
    private EntityManager entityManager;

    public ReservationExpiry(PlatformTransactionManager transactionManager, ReservationLifecycle lifecycle,
                             SettlementEventRecorder recorder, LockWaitScope lockWait, ObjectProvider<Clock> clock) {
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.lifecycle = lifecycle;
        this.recorder = recorder;
        this.lockWait = lockWait;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    /**
     * 예약 한 건을 만료합니다.
     *
     * @param cutoff 이 시각보다 엄격히 이르게 만들어진 PENDING 예약만 만료합니다(JVM 시간대 값)
     * @throws RuntimeException 잠금 대기 초과·교착·저장 실패 등. 트랜잭션은 이미 되돌아간 상태입니다
     */
    public ExpiryOutcome expireOne(long reservationId, LocalDateTime cutoff) {
        return transaction.execute(status -> {
            RuntimeException failure = null;
            try {
                lockWait.set(entityManager, LOCK_WAIT_SECONDS);
                ExpiryOutcome outcome = expire(reservationId, cutoff);
                entityManager.flush();
                return outcome;
            } catch (RuntimeException error) {
                failure = error;
                throw error;
            } finally {
                lockWait.restore(entityManager, failure);
            }
        });
    }

    private ExpiryOutcome expire(long reservationId, LocalDateTime cutoff) {
        Reservation reservation = entityManager
                .createQuery("SELECT r FROM Reservation r WHERE r.id = :id", Reservation.class)
                .setParameter("id", reservationId)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getResultStream().findFirst().orElse(null);
        if (reservation == null || reservation.getStatus() != ReservationStatus.PENDING) {
            return ExpiryOutcome.of(ExpiryOutcome.Result.NOT_PENDING);
        }
        LocalDateTime key = reservation.getCreatedAt() != null ? reservation.getCreatedAt() : reservation.getUpdatedAt();
        if (key == null || !key.isBefore(cutoff)) {
            return ExpiryOutcome.of(ExpiryOutcome.Result.NOT_DUE);
        }
        Payment payment = reservation.getPayment();
        if (payment != null && (payment.getStatus() == PaymentStatus.COMPLETED || payment.getStatus() == PaymentStatus.CANCELED)) {
            return new ExpiryOutcome(ExpiryOutcome.Result.NEEDS_REVIEW, payment.getId());
        }
        Long legacyPending = payment != null && payment.getStatus() == PaymentStatus.PENDING ? payment.getId() : null;

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        lifecycle.expireUnpaid(reservation);
        recorder.record(SettlementEventType.RESERVATION_EXPIRED, AggregateType.RESERVATION, reservation.getId(), now,
                new ReservationExpiredPayload(reservation.getId(), CancelType.UNPAID_EXPIRED.name()));
        return new ExpiryOutcome(ExpiryOutcome.Result.EXPIRED, legacyPending);
    }
}
