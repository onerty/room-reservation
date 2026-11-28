package com.onerty.yeogi.batch.reservation;

import com.onerty.yeogi.batch.room.RoomGenerationJobRunner;
import com.onerty.yeogi.common.reservation.ExpiryOutcome;
import com.onerty.yeogi.common.reservation.LockFailures;
import com.onerty.yeogi.common.reservation.ReservationExpiry;
import com.onerty.yeogi.common.reservation.ReservationLifecycle;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * 같은 예약에 겹친 만료·결제(U6 NFR3.19, NFR3.20, NFR8.18, scalability-design 1·2·3.1절). 결제 API는 고객 앱에 있으므로,
 * 결제는 같은 SQL(예약 행 잠금 뒤 상태 확인·변경)을 하는 시험 트랜잭션으로 흉내 냅니다. 실제 결제 API 쪽은 U5
 * {@code PaymentConcurrencyTest}가 확인합니다. 실제 MySQL 격리 스키마가 필요합니다.
 */
@SpringBootTest
class ReservationExpiryConcurrencyTest {

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;
    @MockitoSpyBean private ReservationLifecycle lifecycle;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ReservationExpiry expiry;
    @Autowired private HikariDataSource dataSource;
    @Autowired private TransactionTemplate tx;

    private ExpiryFixture fx;

    @BeforeEach
    void setUp() {
        fx = ExpiryFixture.create(jdbc);
    }

    @org.junit.jupiter.api.AfterEach
    void tearDown() {
        fx.closeLeftovers();
    }

    private static LocalDateTime cutoff() {
        return ExpiryFixture.jvm(Instant.now().minus(Duration.ofMinutes(15)));
    }

    /** 결제 흉내: 다른 연결에서 예약 행을 잠그고 PENDING이면 RESERVED로 바꿔 커밋합니다. 잠근 뒤 본 상태를 돌려줍니다. */
    private String payLike(long id) throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            String status;
            try (Statement statement = connection.createStatement();
                 ResultSet rs = statement.executeQuery("SELECT status FROM reservation WHERE id = " + id + " FOR UPDATE")) {
                rs.next();
                status = rs.getString(1);
            }
            if ("PENDING".equals(status)) {
                try (Statement statement = connection.createStatement()) {
                    statement.executeUpdate("UPDATE reservation SET status = 'RESERVED', version = version + 1 WHERE id = " + id);
                }
            }
            connection.commit();
            return status;
        }
    }

    @Test
    void twoRunsOnTheSameReservationExpireItOnce() throws Exception {
        long id = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<ExpiryOutcome.Result>> runs = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            runs.add(CompletableFuture.supplyAsync(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return expiry.expireOne(id, cutoff()).result();
            }));
        }
        start.countDown();

        List<ExpiryOutcome.Result> results = List.of(runs.get(0).get(15, TimeUnit.SECONDS), runs.get(1).get(15, TimeUnit.SECONDS));

        assertThat(results).containsExactlyInAnyOrder(ExpiryOutcome.Result.EXPIRED, ExpiryOutcome.Result.NOT_PENDING);
        assertThat(fx.state(id)).isEqualTo("CANCELED|rooms=0|stock=2,2|UNPAID_EXPIRED");
        assertThat(fx.events(id)).isEqualTo(2);
    }

    @Test
    void expiryHoldingTheLockFirstMakesWaitingPaymentSeeCanceled() throws Exception {
        long id = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        tx.executeWithoutResult(s -> doAnswer(invocation -> {
            locked.countDown(); // 예약 행을 잠근 뒤, 상태를 바꾸기 직전
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            return invocation.callRealMethod();
        }).when(lifecycle).expireUnpaid(any()));

        CompletableFuture<ExpiryOutcome> expiring = CompletableFuture.supplyAsync(() -> expiry.expireOne(id, cutoff()));
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<String> paying = CompletableFuture.supplyAsync(() -> {
            try {
                return payLike(id);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        Thread.sleep(300);
        assertThat(paying).isNotDone(); // 결제는 예약 행 잠금을 기다립니다
        release.countDown();

        assertThat(expiring.get(15, TimeUnit.SECONDS).result()).isEqualTo(ExpiryOutcome.Result.EXPIRED);
        assertThat(paying.get(15, TimeUnit.SECONDS)).isEqualTo("CANCELED"); // 결제 API라면 409 r0002
        assertThat(fx.state(id)).isEqualTo("CANCELED|rooms=0|stock=2,2|UNPAID_EXPIRED");
    }

    @Test
    void paymentCommittingFirstMakesExpirySkipWithoutReturningStock() throws Exception {
        long id = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));

        assertThat(payLike(id)).isEqualTo("PENDING");
        ExpiryOutcome outcome = expiry.expireOne(id, cutoff());

        assertThat(outcome.result()).isEqualTo(ExpiryOutcome.Result.NOT_PENDING);
        assertThat(fx.state(id)).isEqualTo("RESERVED|rooms=2|stock=1,1|-");
        assertThat(fx.events(id)).isZero();
    }

    @Test
    void paymentInProgressMakesExpiryFailAfterThreeSecondsWithoutChanges() throws Exception {
        long id = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));
        long started;
        long millis;
        try (Connection holder = dataSource.getConnection()) {
            ExpiryFixture.hold(holder, "SELECT id FROM reservation WHERE id = " + id + " FOR UPDATE");
            started = System.nanoTime();
            assertThatThrownBy(() -> expiry.expireOne(id, cutoff())).satisfies(e -> assertThat(LockFailures.isLockFailure(e)).isTrue());
            millis = (System.nanoTime() - started) / 1_000_000;
            holder.rollback();
        }
        System.out.println("[expiry] reservation-row wait timeout after " + millis + "ms");

        assertThat(millis).isBetween(2_500L, 10_000L);
        assertThat(fx.state(id)).isEqualTo("PENDING|rooms=2|stock=1,1|-");
        assertThat(fx.events(id)).isZero();
    }

    @Test
    void expiryLocksOnlyTheReservationRowAmongReadRows() throws Exception {
        long id = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));
        long payment = fx.payment(id, "PENDING");

        // 만료가 읽기만 하는 행(회원·숙소·객실 유형·호스트·결제)을 다른 트랜잭션이 잡아도 기다리지 않습니다.
        // 질의는 예약 표를 조인하지 않습니다(조인하면 FOR UPDATE가 예약 행까지 잠금, U5에서 고친 결함).
        long millis;
        try (Connection holder = dataSource.getConnection()) {
            ExpiryFixture.hold(holder, "SELECT user_id FROM users WHERE user_id = " + fx.userId + " FOR UPDATE");
            ExpiryFixture.hold(holder, "SELECT id FROM accommodation WHERE id = " + fx.accommodationId + " FOR UPDATE");
            ExpiryFixture.hold(holder, "SELECT id FROM room_type WHERE id = " + fx.roomTypeId + " FOR UPDATE");
            ExpiryFixture.hold(holder, "SELECT host_id FROM host WHERE host_id = " + fx.hostId + " FOR UPDATE");
            ExpiryFixture.hold(holder, "SELECT id FROM payment WHERE id = " + payment + " FOR UPDATE");
            long started = System.nanoTime();
            assertThat(expiry.expireOne(id, cutoff()).result()).isEqualTo(ExpiryOutcome.Result.EXPIRED);
            millis = (System.nanoTime() - started) / 1_000_000;
            holder.rollback();
        }

        assertThat(millis).isLessThan(2_500L);
    }
}
