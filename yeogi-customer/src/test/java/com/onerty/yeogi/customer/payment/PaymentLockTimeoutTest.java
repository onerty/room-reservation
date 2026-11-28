package com.onerty.yeogi.customer.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.reservation.ReservationLifecycle;
import com.onerty.yeogi.common.room.Reservation;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * 결제·취소의 잠금 대기, 교착, 버전 충돌(U5 BR5.1, NFR8.13, reliability-design·scalability-design 2절).
 * 다른 트랜잭션이 행을 잡은 상태를 직접 만듭니다. 실제 MySQL 검증 스키마가 필요합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PaymentLockTimeoutTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer issuer;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private HikariDataSource dataSource;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private TransactionTemplate tx;
    @MockitoSpyBean
    private ReservationLifecycle lifecycle;

    private PaymentTestSupport t;

    @BeforeEach
    void setUp() {
        t = new PaymentTestSupport(mvc, issuer, jdbc, objectMapper);
    }

    private static void hold(Connection connection, String sql) throws SQLException {
        connection.setAutoCommit(false);
        try (Statement statement = connection.createStatement()) {
            statement.executeQuery(sql).close();
        }
    }

    /** 재고 행 하나만 잠그는 질의. 예약 표를 조인하면 FOR UPDATE가 예약 행까지 잠그므로 날짜를 먼저 읽어 둡니다. */
    private String stockRow(long reservationId, int night) {
        String date = jdbc.queryForObject("SELECT DATE_FORMAT(DATE_ADD(check_in, INTERVAL " + night + " DAY), '%Y-%m-%d') "
                + "FROM reservation WHERE id = ?", String.class, reservationId);
        return "SELECT stock FROM room_type_stock WHERE room_type_id = " + t.fx.roomTypeId + " AND date = '" + date + "' FOR UPDATE";
    }

    private void assertPoolConnectionsHaveGlobalWait(int globalWait) throws SQLException {
        List<Connection> all = new ArrayList<>();
        try {
            for (int i = 0; i < dataSource.getMaximumPoolSize(); i++) {
                all.add(dataSource.getConnection());
            }
            for (Connection connection : all) {
                try (Statement statement = connection.createStatement();
                     ResultSet rs = statement.executeQuery("SELECT @@SESSION.innodb_lock_wait_timeout")) {
                    rs.next();
                    assertThat(rs.getInt(1)).isEqualTo(globalWait);
                }
            }
        } finally {
            for (Connection connection : all) {
                connection.close();
            }
        }
    }

    @Test
    void waitingOnLockedReservationRowIs409L0001AndWaitIsRestored() throws Exception {
        long id = t.reservation();
        int globalWait = jdbc.queryForObject("SELECT @@GLOBAL.innodb_lock_wait_timeout", Integer.class);

        try (Connection holder = dataSource.getConnection()) {
            hold(holder, "SELECT id FROM reservation WHERE id = " + id + " FOR UPDATE");
            long started = System.nanoTime();
            MvcResult result = t.pay(id, 100_000);
            long millis = (System.nanoTime() - started) / 1_000_000;
            holder.rollback();
            System.out.println("[payment] reservation-row wait timeout after " + millis + "ms");

            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(t.code(result)).isEqualTo("l0001");
            assertThat(millis).isBetween(2_500L, 10_000L);
        }
        assertThat(t.state(id)).isEqualTo("PENDING|-|rooms=2|cancel=0");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempt WHERE reservation_id = ?", Integer.class, id)).isZero();
        assertPoolConnectionsHaveGlobalWait(globalWait);
    }

    @Test
    void cancelBlockedOnStockRowIs409L0001WithoutPartialStateThenSucceeds() throws Exception {
        long id = t.reservation();
        t.pay(id, 100_000);
        int stockBefore = t.stockOf(id);

        try (Connection holder = dataSource.getConnection()) {
            hold(holder, stockRow(id, 1));
            MvcResult result = t.cancel(id);
            holder.rollback();

            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(t.code(result)).isEqualTo("l0001");
        }
        // 결정적 1205 경로: 결제·환불 기록·예약·재고·객실·사건이 하나도 바뀌지 않습니다.
        assertThat(t.state(id)).isEqualTo("RESERVED|COMPLETED|rooms=2|cancel=0");
        assertThat(t.stockOf(id)).isEqualTo(stockBefore);
        assertThat(t.events(id)).isEqualTo(3);

        assertThat(t.cancel(id).getResponse().getStatus()).isEqualTo(200);
        assertThat(t.state(id)).isEqualTo("CANCELED|CANCELED|rooms=0|cancel=1");
    }

    @Test
    /**
     * 반대 순서로 재고 행을 잡는 다른 트랜잭션과 겹친 취소(NFR3.18). InnoDB가 교착을 감지해 희생자를 고르거나, 그 전에 대기 3초가
     * 끝날 수 있으므로 교착 발생 자체는 단정하지 않습니다. 단정하는 것은 어느 경우든 "전부 아니면 전무"(부분 상태·500 없음)이고,
     * 어떤 경로였는지는 출력합니다(otherLost=다른 트랜잭션이 희생자). 교착 판정 코드 1213은 {@code LockFailures} 시험이 봅니다.
     */
    void cancelRacingReverseOrderStockLockIsAllOrNothing() throws Exception {
        long id = t.reservation();
        t.pay(id, 100_000);
        int stockBefore = t.stockOf(id);
        int status;
        boolean otherLost = false;

        try (Connection other = dataSource.getConnection()) {
            hold(other, stockRow(id, 1)); // 둘째 날을 먼저 잡습니다(취소는 첫째 날부터 바꿈).
            try (Statement statement = other.createStatement()) {
                for (int i = 0; i < 200; i++) {
                    statement.addBatch("INSERT INTO users (nickname, user_identifier, user_type) VALUES ('dl', '"
                            + UUID.randomUUID() + "@u5.test', 0)");
                }
                statement.executeBatch();
            }
            CountDownLatch sent = new CountDownLatch(1);
            CompletableFuture<MvcResult> cancel = CompletableFuture.supplyAsync(() -> {
                sent.countDown();
                try {
                    return t.cancel(id);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            assertThat(sent.await(5, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(700);
            try (Statement statement = other.createStatement()) {
                statement.executeQuery(stockRow(id, 0)).close();
            } catch (SQLException deadlockOrTimeout) {
                otherLost = true;
            }
            MvcResult result = cancel.get(15, TimeUnit.SECONDS);
            other.rollback();
            status = result.getResponse().getStatus();
            System.out.println("[payment] deadlock otherLost=" + otherLost + " cancelStatus=" + status);
            assertThat(status).isIn(200, 409);
            if (status == 409) {
                assertThat(t.code(result)).isEqualTo("l0001");
            }
        }
        // 어느 쪽이 지든 부분 상태가 없습니다.
        if (status == 200) {
            assertThat(t.state(id)).isEqualTo("CANCELED|CANCELED|rooms=0|cancel=1");
            assertThat(t.stockOf(id)).isEqualTo(stockBefore + 2);
        } else {
            assertThat(t.state(id)).isEqualTo("RESERVED|COMPLETED|rooms=2|cancel=0");
            assertThat(t.stockOf(id)).isEqualTo(stockBefore);
            assertThat(t.events(id)).isEqualTo(3);
        }
    }

    @Test
    void versionConflictAtFlushIs409L0003AndRollsBackEverything() throws Exception {
        long id = t.reservation();
        // 결제 트랜잭션 안에서(같은 연결) 예약 버전을 올려, flush 때 @Version 충돌이 나게 합니다(커밋 시점 예외 경로).
        tx.executeWithoutResult(status -> doAnswer(invocation -> {
            Reservation reservation = invocation.getArgument(0);
            jdbc.update("UPDATE reservation SET version = version + 1 WHERE id = ?", reservation.getId());
            return invocation.callRealMethod();
        }).when(lifecycle).markPaid(any()));

        MvcResult result = t.pay(id, 100_000);

        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(t.code(result)).isEqualTo("l0003");
        assertThat(t.state(id)).isEqualTo("PENDING|-|rooms=2|cancel=0");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempt WHERE reservation_id = ?", Integer.class, id)).isZero();
        assertThat(t.events(id)).isEqualTo(1);
    }

    @Test
    void paymentLocksOnlyTheReservationRow() throws Exception {
        long id = t.reservation();

        // 재고 두 행, 숙소, 호스트, 회원 행을 다른 트랜잭션이 잡고 있어도 결제는 기다리지 않습니다.
        try (Connection holder = dataSource.getConnection()) {
            hold(holder, stockRow(id, 0));
            hold(holder, stockRow(id, 1));
            hold(holder, "SELECT id FROM accommodation WHERE id = " + t.fx.accommodationId + " FOR UPDATE");
            hold(holder, "SELECT host_id FROM host WHERE host_id = " + t.fx.hostId + " FOR UPDATE");
            hold(holder, "SELECT user_id FROM users WHERE user_id = " + t.fx.userId + " FOR UPDATE");
            long started = System.nanoTime();
            MvcResult result = t.pay(id, 100_000);
            long millis = (System.nanoTime() - started) / 1_000_000;
            holder.rollback();
            System.out.println("[payment] only-reservation-lock status=" + result.getResponse().getStatus() + " body="
                    + result.getResponse().getContentAsString() + " after " + millis + "ms");

            assertThat(result.getResponse().getStatus()).isEqualTo(200);
            assertThat(millis).isLessThan(2_500L);
        }
        assertThat(t.state(id)).isEqualTo("RESERVED|COMPLETED|rooms=2|cancel=0");
    }
}
