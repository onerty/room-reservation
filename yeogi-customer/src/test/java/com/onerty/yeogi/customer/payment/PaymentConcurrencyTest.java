package com.onerty.yeogi.customer.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.reservation.ReservationLifecycle;
import com.onerty.yeogi.common.room.Reservation;
import com.onerty.yeogi.customer.reservation.ReservationRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 같은 예약에 동시에 오는 결제·취소·만료(U5 BR5.1, ADR-010, scalability-design 2·3절). 예약 행 잠금으로 차례로 처리되고,
 * 확정 결제·환불 기록·사건이 한 번만 생기는지 봅니다. 만료는 U6이 쓸 {@code ReservationLifecycle.expireUnpaid}를 시험
 * 트랜잭션(TransactionTemplate)에서 불러 흉내 내고, 순서는 잠금과 래치로 고정합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PaymentConcurrencyTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer issuer;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private TransactionTemplate tx;
    @Autowired
    private ReservationRepository reservations;
    @Autowired
    private ReservationLifecycle lifecycle;
    @PersistenceContext
    private EntityManager entityManager;

    private PaymentTestSupport t;

    @BeforeEach
    void setUp() {
        t = new PaymentTestSupport(mvc, issuer, jdbc, objectMapper);
    }

    private <T> List<T> concurrently(int n, java.util.concurrent.Callable<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<CompletableFuture<T>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                futures.add(CompletableFuture.supplyAsync(() -> {
                    try {
                        start.await();
                        return task.call();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                }, pool));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (CompletableFuture<T> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private int count(String sql, long id) {
        return jdbc.queryForObject(sql, Integer.class, id);
    }

    @Test
    void tenConcurrentPaymentsCreateExactlyOnePaymentAndEvent() throws Exception {
        long id = t.reservation();

        List<String> outcomes = concurrently(10, () -> {
            MvcResult r = t.pay(id, 100_000);
            return r.getResponse().getStatus() + ":" + (r.getResponse().getStatus() == 200 ? "ok" : t.code(r));
        });

        System.out.println("[payment] 10 concurrent pays " + outcomes);
        assertThat(outcomes).filteredOn("200:ok"::equals).hasSize(1);
        assertThat(outcomes).filteredOn(o -> !o.equals("200:ok")).allMatch("409:r0002"::equals);
        assertThat(count("SELECT COUNT(*) FROM payment WHERE reservation_id = ?", id)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM payment_attempt WHERE reservation_id = ? AND result = 'SUCCEEDED'", id)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM settlement_event WHERE event_type = 'PAYMENT_COMPLETED' "
                + "AND JSON_EXTRACT(payload, '$.reservationId') = ?", id)).isEqualTo(1);
        assertThat(t.state(id)).isEqualTo("RESERVED|COMPLETED|rooms=2|cancel=0");
    }

    @Test
    void twoConcurrentCancelsRefundOnceAndReturnStockOnce() throws Exception {
        long id = t.reservation();
        t.pay(id, 100_000);
        int stockBefore = t.stockOf(id);

        List<String> outcomes = concurrently(2, () -> {
            MvcResult r = t.cancel(id);
            return r.getResponse().getStatus() + ":" + (r.getResponse().getStatus() == 200 ? "ok" : t.code(r));
        });

        System.out.println("[payment] 2 concurrent cancels " + outcomes);
        assertThat(outcomes).containsExactlyInAnyOrder("200:ok", "400:r0004");
        assertThat(t.state(id)).isEqualTo("CANCELED|CANCELED|rooms=0|cancel=1");
        assertThat(t.stockOf(id)).isEqualTo(stockBefore + 2);
        assertThat(count("SELECT COUNT(*) FROM settlement_event WHERE event_type = 'PAYMENT_REFUNDED' "
                + "AND JSON_EXTRACT(payload, '$.reservationId') = ?", id)).isEqualTo(1);
    }

    @Test
    void expiryHoldingTheLockFirstMakesWaitingPaymentFailWith409() throws Exception {
        long id = t.reservation();
        int stockBefore = t.stockOf(id);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch paymentSent = new CountDownLatch(1);

        CompletableFuture<Void> expiry = CompletableFuture.runAsync(() -> tx.executeWithoutResult(status -> {
            Reservation reservation = reservations.findForUpdate(id).orElseThrow();
            locked.countDown();
            try {
                assertThat(paymentSent.await(5, TimeUnit.SECONDS)).isTrue();
                Thread.sleep(500); // 결제가 예약 행 잠금을 기다리는 동안
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            lifecycle.expireUnpaid(reservation);
        }));
        assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<MvcResult> pay = CompletableFuture.supplyAsync(() -> {
            paymentSent.countDown();
            try {
                return t.pay(id, 100_000);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        expiry.get(15, TimeUnit.SECONDS);
        MvcResult result = pay.get(15, TimeUnit.SECONDS);

        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(t.code(result)).isEqualTo("r0002");
        assertThat(t.state(id)).isEqualTo("CANCELED|-|rooms=0|cancel=0");
        assertThat(t.stockOf(id)).isEqualTo(stockBefore + 2);
        assertThat(count("SELECT COUNT(*) FROM payment_attempt WHERE reservation_id = ?", id)).isZero();
    }

    @Test
    void paymentCommittingFirstMakesUnlockedExpiryFailOnVersion() throws Exception {
        long id = t.reservation();
        int stockBefore = t.stockOf(id);
        AtomicReference<MvcResult> paid = new AtomicReference<>();
        AtomicReference<Throwable> expiryFailure = new AtomicReference<>();

        // 기존 만료 배치처럼 잠그지 않고 읽은 뒤(버전 v), 그 사이 결제가 커밋되면 만료 저장은 @Version으로 실패해야 합니다.
        try {
            tx.executeWithoutResult(status -> {
                Reservation stale = reservations.findById(id).orElseThrow();
                try {
                    paid.set(CompletableFuture.supplyAsync(() -> {
                        try {
                            return t.pay(id, 100_000);
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    }).get(15, TimeUnit.SECONDS));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                lifecycle.expireUnpaid(stale);
                entityManager.flush();
            });
        } catch (OptimisticLockingFailureException | jakarta.persistence.OptimisticLockException expected) {
            expiryFailure.set(expected); // EntityManager.flush는 JPA 예외를 그대로 올립니다.
        }

        assertThat(paid.get().getResponse().getStatus()).isEqualTo(200);
        assertThat(expiryFailure.get()).as("unlocked expiry must lose on @Version").isNotNull();
        assertThat(t.state(id)).isEqualTo("RESERVED|COMPLETED|rooms=2|cancel=0");
        assertThat(t.stockOf(id)).isEqualTo(stockBefore);
        assertThat(jdbc.queryForObject("SELECT cancel_type FROM reservation WHERE id = ?", String.class, id)).isNull();
    }
}
