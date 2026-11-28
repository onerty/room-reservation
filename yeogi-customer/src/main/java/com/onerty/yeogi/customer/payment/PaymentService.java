package com.onerty.yeogi.customer.payment;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.payment.PaymentCompletedPayload;
import com.onerty.yeogi.common.payment.PaymentRefundedPayload;
import com.onerty.yeogi.common.reservation.LockFailures;
import com.onerty.yeogi.common.reservation.ReservationLifecycle;
import com.onerty.yeogi.common.room.Payment;
import com.onerty.yeogi.common.room.PaymentAttempt;
import com.onerty.yeogi.common.room.PaymentCancel;
import com.onerty.yeogi.common.room.Reservation;
import com.onerty.yeogi.common.room.enums.CancelType;
import com.onerty.yeogi.common.room.enums.PaymentAttemptResult;
import com.onerty.yeogi.common.room.enums.PaymentStatus;
import com.onerty.yeogi.common.room.enums.ReservationStatus;
import com.onerty.yeogi.common.settlement.outbox.AggregateType;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventRecorder;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventType;
import com.onerty.yeogi.customer.payment.dto.CancelPaymentRequest;
import com.onerty.yeogi.customer.payment.dto.CancelPaymentResponse;
import com.onerty.yeogi.customer.payment.dto.CreatePaymentRequest;
import com.onerty.yeogi.customer.payment.dto.CreatePaymentResponse;
import com.onerty.yeogi.customer.reservation.ReservationRepository;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManager;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PersistenceContext;
import org.hibernate.Session;
import org.hibernate.StaleObjectStateException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * 결제·취소(U5 functional-spec 3.1·3.2). 각각 한 트랜잭션(READ COMMITTED)에서 예약 행만 배타 잠그고 판단한 뒤,
 * 확정 결제·결제 시도·환불 기록·예약 상태·객실·재고·정산 사건을 함께 커밋합니다(BR1, BR2, BR3, BR5).
 *
 * <ul>
 *   <li>잠금 대기 한도 3초는 이 트랜잭션에만 걸고 끝나면 되돌립니다(U4와 같은 방식, NFR8.13).</li>
 *   <li>잠금 대기 초과·교착은 409 l0001, 잠금 없이 도는 기존 만료 배치와의 {@code @Version} 충돌은 409 l0003입니다.
 *       커밋 시점 예외를 놓치지 않도록 {@code try} 안에서 flush합니다(reliability-design).</li>
 *   <li>시각은 Clock에서 한 번 얻어 마이크로초로 자릅니다. DB에는 UTC로 저장되고 사건 시각과 같습니다(ADR-015).</li>
 * </ul>
 */
@Service
public class PaymentService {

    static final String PAY_LOGGER = "payment.pay";
    static final String CANCEL_LOGGER = "payment.cancel";
    static final int LOCK_WAIT_SECONDS = 3;
    static final int MAX_REASON_LENGTH = 255;
    private static final Logger payLog = LoggerFactory.getLogger(PAY_LOGGER);
    private static final Logger cancelLog = LoggerFactory.getLogger(CANCEL_LOGGER);
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final Map<ErrorType, String> REASONS = Map.of(
            ErrorType.PAYMENT_RESERVATION_FORBIDDEN, "forbidden",
            ErrorType.RESERVATION_ALREADY_PAID, "not_pending",
            ErrorType.PAYMENT_PENDING_REVIEW, "legacy_pending",
            ErrorType.ACCOMMODATION_HOST_NOT_FOUND, "no_attribution",
            ErrorType.RESERVATION_NOT_FOUND, "not_found",
            ErrorType.RESERVATION_NOT_PAYABLE, "not_reserved",
            ErrorType.PAYMENT_NOT_FOUND_OR_ALREADY_CANCELED, "no_completed_payment",
            ErrorType.INVALID_REQUEST_FORMAT, "invalid_reason",
            ErrorType.LOCK_ACQUISITION_FAILED, "lock_timeout",
            ErrorType.CONCURRENT_RESERVATION_CONFLICT, "conflict");

    private final ReservationRepository reservationRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentAttemptRepository attemptRepository;
    private final PaymentCancelRepository cancelRepository;
    private final ReservationLifecycle lifecycle;
    private final SettlementEventRecorder recorder;
    private final DataSource dataSource;
    private final Clock clock;

    @PersistenceContext
    private EntityManager entityManager;

    public PaymentService(ReservationRepository reservationRepository, PaymentRepository paymentRepository,
                          PaymentAttemptRepository attemptRepository, PaymentCancelRepository cancelRepository,
                          ReservationLifecycle lifecycle, SettlementEventRecorder recorder, DataSource dataSource,
                          ObjectProvider<Clock> clock) {
        this.reservationRepository = reservationRepository;
        this.paymentRepository = paymentRepository;
        this.attemptRepository = attemptRepository;
        this.cancelRepository = cancelRepository;
        this.lifecycle = lifecycle;
        this.recorder = recorder;
        this.dataSource = dataSource;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    /** 결제(흐름 3.1). 금액 불일치는 시도를 저장하고 {@link PayResult#amountMismatch()}로 정상 커밋합니다. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PayResult pay(CreatePaymentRequest req, long memberId) {
        RuntimeException failure = null;
        try {
            setSessionLockWait(Integer.toString(LOCK_WAIT_SECONDS));
            PayResult result = doPay(req, memberId);
            entityManager.flush();
            if (result.isAmountMismatch()) {
                payLog.info("payment.pay result=rejected reservationId={} reason=amount_mismatch", req.reservationId());
            } else {
                payLog.info("payment.pay result=success reservationId={} paymentId={}", req.reservationId(), result.response().id());
            }
            return result;
        } catch (RuntimeException error) {
            failure = translate(error);
            logRejection(payLog, "payment.pay", req.reservationId(), failure);
            throw failure;
        } finally {
            restoreSessionLockWait(failure);
        }
    }

    /** 취소(흐름 3.2). 전액 환불 기록 한 건과 환불 사건을 남깁니다. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CancelPaymentResponse cancelPayment(CancelPaymentRequest req, long memberId) {
        RuntimeException failure = null;
        try {
            if (req.reason() != null && req.reason().length() > MAX_REASON_LENGTH) {
                throw new YeogiException(ErrorType.INVALID_REQUEST_FORMAT);
            }
            setSessionLockWait(Integer.toString(LOCK_WAIT_SECONDS));
            long refundId = doCancel(req, memberId);
            entityManager.flush();
            cancelLog.info("payment.cancel result=success reservationId={} refundId={}", req.reservationId(), refundId);
            return new CancelPaymentResponse(req.reservationId());
        } catch (RuntimeException error) {
            failure = translate(error);
            logRejection(cancelLog, "payment.cancel", req.reservationId(), failure);
            throw failure;
        } finally {
            restoreSessionLockWait(failure);
        }
    }

    private PayResult doPay(CreatePaymentRequest req, long memberId) {
        Reservation reservation = lockOwned(req.reservationId(), memberId);
        if (reservation.getStatus() != ReservationStatus.PENDING) {
            throw new YeogiException(ErrorType.RESERVATION_ALREADY_PAID);
        }
        Payment linked = reservation.getPayment();
        if (linked != null) {
            throw new YeogiException(linked.getStatus() == PaymentStatus.PENDING
                    ? ErrorType.PAYMENT_PENDING_REVIEW : ErrorType.RESERVATION_ALREADY_PAID);
        }
        if (reservation.getAccommodation() == null || reservation.getHost() == null) {
            throw new YeogiException(ErrorType.ACCOMMODATION_HOST_NOT_FOUND);
        }

        Instant now = now();
        LocalDateTime t = entityTime(now);
        if (reservation.getTotalPrice() != req.amount()) {
            attemptRepository.save(attempt(reservation, req.amount(), PaymentAttemptResult.AMOUNT_MISMATCH, null, memberId, t));
            return PayResult.amountMismatch();
        }

        Payment payment = paymentRepository.save(Payment.builder()
                .reservation(reservation)
                .amount(req.amount())
                .status(PaymentStatus.COMPLETED)
                .paidAt(t)
                .createdAt(t)
                .updatedAt(t)
                .build());
        reservation.setPayment(payment);
        attemptRepository.save(attempt(reservation, req.amount(), PaymentAttemptResult.SUCCEEDED, payment, memberId, t));
        lifecycle.markPaid(reservation);
        recorder.record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, payment.getId(), now,
                new PaymentCompletedPayload(reservation.getId(), reservation.getAccommodation().getId(),
                        reservation.getHost().getId(), reservation.getCheckOut(), payment.getId(), payment.getAmount(), now));
        // 응답의 paidAt은 UTC입니다(functional-spec 2절).
        return PayResult.paid(new CreatePaymentResponse(payment.getId(), payment.getAmount(),
                LocalDateTime.ofInstant(now, ZoneOffset.UTC), reservation.getId()));
    }

    private long doCancel(CancelPaymentRequest req, long memberId) {
        Reservation reservation = lockOwned(req.reservationId(), memberId);
        if (reservation.getStatus() != ReservationStatus.RESERVED) {
            throw new YeogiException(ErrorType.RESERVATION_NOT_PAYABLE);
        }
        Payment payment = reservation.getPayment();
        if (payment == null || payment.getStatus() != PaymentStatus.COMPLETED) {
            throw new YeogiException(ErrorType.PAYMENT_NOT_FOUND_OR_ALREADY_CANCELED);
        }

        Instant now = now();
        LocalDateTime t = entityTime(now);
        payment.setStatus(PaymentStatus.CANCELED);
        payment.setUpdatedAt(t);
        // 현행 정책은 전액 환불이므로 한 결제의 환불 합은 결제 금액과 같습니다(BR2.4).
        PaymentCancel refund = cancelRepository.save(PaymentCancel.builder()
                .payment(payment)
                .refundAmount(payment.getAmount())
                .canceledAt(t)
                .reason(req.reason())
                .cancelType(CancelType.CUSTOMER_CANCEL)
                .createdAt(t)
                .build());
        lifecycle.cancelByCustomer(reservation);
        recorder.record(SettlementEventType.PAYMENT_REFUNDED, AggregateType.PAYMENT, payment.getId(), now,
                new PaymentRefundedPayload(reservation.getId(), payment.getId(), refund.getId(), refund.getRefundAmount(), now,
                        CancelType.CUSTOMER_CANCEL.name()));
        return refund.getId();
    }

    /** 예약 행만 배타 잠가 읽고 토큰 회원과 같은지 확인합니다(BR1.1, BR5.1). */
    private Reservation lockOwned(Long reservationId, long memberId) {
        if (reservationId == null) {
            throw new YeogiException(ErrorType.INVALID_REQUEST_FORMAT);
        }
        Reservation reservation = reservationRepository.findForUpdate(reservationId)
                .orElseThrow(() -> new YeogiException(ErrorType.RESERVATION_NOT_FOUND));
        if (reservation.getUser() == null || !Long.valueOf(memberId).equals(reservation.getUser().getUserId())) {
            throw new YeogiException(ErrorType.PAYMENT_RESERVATION_FORBIDDEN);
        }
        return reservation;
    }

    private static PaymentAttempt attempt(Reservation reservation, int amount, PaymentAttemptResult result, Payment payment,
                                          long memberId, LocalDateTime t) {
        return PaymentAttempt.builder()
                .reservation(reservation)
                .requestedAmount(amount)
                .expectedAmount(reservation.getTotalPrice())
                .result(result)
                .payment(payment)
                .requestedBy(memberId)
                .attemptedAt(t)
                .build();
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * 엔티티의 {@code LocalDateTime}은 JVM 시간대 값이고, Hibernate({@code hibernate.jdbc.time_zone: UTC})가 저장할 때 UTC로
     * 바꿉니다(U1 security-design 5절). 그래서 DB 값은 JVM 시간대와 관계없이 {@code now}의 UTC 시각과 같습니다.
     */
    private static LocalDateTime entityTime(Instant now) {
        return LocalDateTime.ofInstant(now, ZoneId.systemDefault());
    }

    private static RuntimeException translate(RuntimeException error) {
        if (error instanceof YeogiException) {
            return error;
        }
        if (LockFailures.isLockFailure(error)) {
            return wrap(ErrorType.LOCK_ACQUISITION_FAILED, error);
        }
        if (isOptimisticConflict(error)) {
            return wrap(ErrorType.CONCURRENT_RESERVATION_CONFLICT, error);
        }
        return error;
    }

    private static boolean isOptimisticConflict(Throwable error) {
        Map<Throwable, Boolean> seen = new IdentityHashMap<>();
        for (Throwable cause = error; cause != null && seen.put(cause, true) == null; cause = cause.getCause()) {
            if (cause instanceof OptimisticLockingFailureException || cause instanceof OptimisticLockException
                    || cause instanceof StaleObjectStateException) {
                return true;
            }
        }
        return false;
    }

    private static YeogiException wrap(ErrorType type, RuntimeException cause) {
        YeogiException failure = new YeogiException(type);
        failure.initCause(cause);
        return failure;
    }

    private static void logRejection(Logger logger, String event, Long reservationId, RuntimeException failure) {
        if (!(failure instanceof YeogiException yeogi) || !REASONS.containsKey(yeogi.getErrorType())) {
            logger.warn("{} result=error reservationId={} error={}", event, reservationId, failure.getClass().getSimpleName());
            return;
        }
        logger.info("{} result=rejected reservationId={} reason={}", event, reservationId, REASONS.get(yeogi.getErrorType()));
    }

    /** JDBC 문장으로 직접 실행합니다(JPA 네이티브 질의는 실행 전에 flush해서 원래 예외를 가릴 수 있음, U4와 같음). */
    private void setSessionLockWait(String value) {
        entityManager.unwrap(Session.class).doWork(connection -> execute(connection, value));
    }

    private void restoreSessionLockWait(RuntimeException primary) {
        try {
            entityManager.unwrap(Session.class).doWork(connection -> {
                try {
                    execute(connection, "DEFAULT");
                } catch (SQLException restoreFailure) {
                    evict(connection);
                    throw restoreFailure;
                }
            });
        } catch (RuntimeException restoreFailure) {
            log.error("payment lock wait restore failed; connection evicted");
            if (primary != null) {
                primary.addSuppressed(restoreFailure);
            } else {
                throw restoreFailure;
            }
        }
    }

    private static void execute(Connection connection, String value) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET SESSION innodb_lock_wait_timeout = " + value);
        }
    }

    private void evict(Connection connection) {
        try {
            if (dataSource.isWrapperFor(HikariDataSource.class)) {
                dataSource.unwrap(HikariDataSource.class).evictConnection(connection);
            }
        } catch (SQLException | RuntimeException ignored) {
            // 풀에서 빼지 못해도 원래 오류를 우선합니다. 끊긴 연결은 풀이 검사할 때 버립니다.
        }
    }
}
