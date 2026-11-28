package com.onerty.yeogi.customer.reservation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 잠금 대기 초과와 교착(U4 BR5.4, NFR8.4, NFR8.8). 다른 트랜잭션이 재고 행을 잡은 상태를 직접 만듭니다.
 * 실제 MySQL 검증 스키마와 Redis가 필요합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReservationLockTimeoutTest {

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

    private ReservationTestFixture fx;

    @BeforeEach
    void setUp() {
        fx = ReservationTestFixture.create(jdbc);
    }

    private String lockRow(LocalDate night) {
        return "SELECT stock FROM room_type_stock WHERE room_type_id = " + fx.roomTypeId + " AND date = '" + night + "' FOR UPDATE";
    }

    private MvcResult reserve(LocalDate in, int nights) throws Exception {
        return mvc.perform(ReservationTestFixture.reservation(issuer, fx.body(fx.userId, in, in.plusDays(nights)))).andReturn();
    }

    private String code(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("meta").get("code").asText();
    }

    @Test
    void lockWaitTimeoutIs409AndPoolConnectionsGetDefaultWaitBack() throws Exception {
        LocalDate in = fx.baseDate;
        fx.open(in, 2, 2);
        fx.open(in.plusDays(1), 2, 2);
        int globalWait = jdbc.queryForObject("SELECT @@GLOBAL.innodb_lock_wait_timeout", Integer.class);

        try (Connection holder = dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try (Statement statement = holder.createStatement()) {
                statement.executeQuery(lockRow(in.plusDays(1))).close();
            }
            long started = System.nanoTime();
            MvcResult result = reserve(in, 2);
            long millis = (System.nanoTime() - started) / 1_000_000;
            System.out.println("[lock] wait timeout after " + millis + "ms");
            holder.rollback();

            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(code(result)).isEqualTo("l0001");
            assertThat(millis).isBetween(2_500L, 10_000L);
        }
        assertThat(fx.reservations(in)).isZero();
        assertThat(fx.stock(in)).isEqualTo(2);
        assertThat(fx.linkedRooms(in)).isZero();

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
    void deadlockLoserIs409WithoutChanges() throws Exception {
        LocalDate first = fx.baseDate;
        LocalDate second = first.plusDays(1);
        fx.open(first, 2, 2);
        fx.open(second, 2, 2);

        try (Connection other = dataSource.getConnection()) {
            other.setAutoCommit(false);
            try (Statement statement = other.createStatement()) {
                // 반대 순서(둘째 날 먼저)로 잡고, 행을 많이 바꿔 무겁게 해서 InnoDB가 예약 요청을 희생자로 고르게 합니다.
                statement.executeQuery(lockRow(second)).close();
                for (int i = 0; i < 200; i++) {
                    statement.addBatch("INSERT INTO users (nickname, user_identifier, user_type) VALUES ('dl', '"
                            + UUID.randomUUID() + "@u4.test', 0)");
                }
                statement.executeBatch();
            }
            CountDownLatch sent = new CountDownLatch(1);
            CompletableFuture<MvcResult> request = CompletableFuture.supplyAsync(() -> {
                sent.countDown();
                try {
                    return reserve(first, 2);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            assertThat(sent.await(5, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(700);
            boolean otherLost = false;
            try (Statement statement = other.createStatement()) {
                statement.executeQuery(lockRow(first)).close();
            } catch (java.sql.SQLException deadlock) {
                otherLost = true;
            }
            MvcResult result = request.get(15, TimeUnit.SECONDS);
            other.rollback();

            System.out.println("[lock] deadlock otherLost=" + otherLost + " status=" + result.getResponse().getStatus());
            assertThat(otherLost).as("InnoDB should pick the lighter reservation transaction as the victim").isFalse();
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(code(result)).isEqualTo("l0001");
        }
        assertThat(fx.reservations(first)).isZero();
        assertThat(fx.stock(first)).isEqualTo(2);
        assertThat(fx.stock(second)).isEqualTo(2);
        assertThat(fx.linkedRooms(first)).isZero();
    }
}
