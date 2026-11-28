package com.onerty.yeogi.common.reservation;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 예약 한 건 만료(U6 BR2·BR3)를 공통 모듈에서 확인합니다. 배치 시험이 흐름 전체를 보고, 여기서는 결과 분류·잠금 대기 복원·이전 결제
 * 처리를 직접 봅니다. 실제 MySQL 검증 스키마가 필요합니다. 행은 지우지 않습니다.
 */
@SpringBootTest
class ReservationExpiryIntegrationTest {

    @Autowired private ReservationExpiry expiry;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private HikariDataSource dataSource;

    private long roomTypeId;
    private long userId;
    private LocalDate next;

    @BeforeEach
    void setUp() {
        long hostId = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);
        jdbc.update("INSERT INTO host (host_id) VALUES (?)", hostId);
        jdbc.update("INSERT INTO accommodation (name, host_id) VALUES ('exp', ?)", hostId);
        long accommodationId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO room_type (name, capacity, price_per_night, accommodation_id) VALUES ('exp', 2, 1000, ?)",
                accommodationId);
        roomTypeId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        String tag = UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("INSERT INTO users (nickname, user_identifier, user_password, user_type) VALUES (?, ?, 'x', 0)", "e" + tag,
                tag + "@exp.test");
        userId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        next = LocalDate.of(2032, 1, 1).plusDays(ThreadLocalRandom.current().nextInt(0, 10_000));
    }

    /** 남은 PENDING 예약(확인 필요 건 포함)을 닫아 공유 검증 스키마의 배치 시험 대상에서 빼냅니다. */
    @org.junit.jupiter.api.AfterEach
    void closeLeftovers() {
        jdbc.update("UPDATE reservation SET status = 'CANCELED' WHERE room_type_id = ? AND status = 'PENDING'", roomTypeId);
    }

    /** 1박 PENDING 예약(객실 연결, 재고 0). 시각은 UTC 원시 값입니다. */
    private long pending(LocalDateTime createdUtc, LocalDateTime updatedUtc) {
        LocalDate in = next;
        next = next.plusDays(2);
        jdbc.update("INSERT INTO reservation (guest_count, total_price, status, user_id, room_type_id, check_in, check_out, created_at, "
                + "updated_at, version) VALUES (2, 1000, 'PENDING', ?, ?, ?, ?, ?, ?, 0)", userId, roomTypeId, in, in.plusDays(1),
                createdUtc, updatedUtc);
        long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO room (id, date, status, room_type_id, reservation_id) VALUES (?, ?, 'RESERVED', ?, ?)",
                "exp-" + UUID.randomUUID(), in, roomTypeId, id);
        jdbc.update("INSERT INTO room_type_stock (date, room_type_id, stock) VALUES (?, ?, 0)", in, roomTypeId);
        return id;
    }

    private static LocalDateTime minutesAgoUtc(long minutes) {
        return LocalDateTime.now(ZoneOffset.UTC).minusMinutes(minutes);
    }

    private static LocalDateTime cutoff() {
        return LocalDateTime.now().minusMinutes(15); // JVM 시간대 값(엔티티와 같음)
    }

    private String state(long id) {
        return jdbc.queryForObject("SELECT CONCAT(status, '|', IFNULL(cancel_type, '-'), '|', (SELECT COUNT(*) FROM settlement_event "
                + "WHERE JSON_EXTRACT(payload, '$.reservationId') = r.id)) FROM reservation r WHERE id = ?", String.class, id);
    }

    private long payment(long reservationId, String status) {
        jdbc.update("INSERT INTO payment (amount, status, reservation_id) VALUES (1000, ?, ?)", status, reservationId);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    @Test
    void classifiesEveryOutcome() {
        long due = pending(minutesAgoUtc(20), minutesAgoUtc(20));
        long recent = pending(minutesAgoUtc(1), minutesAgoUtc(1));
        long fallback = pending(null, minutesAgoUtc(20));
        long noTime = pending(null, null);
        long reviewed = pending(minutesAgoUtc(20), minutesAgoUtc(20));
        long completed = payment(reviewed, "COMPLETED");
        long legacy = pending(minutesAgoUtc(20), minutesAgoUtc(20));
        long legacyPayment = payment(legacy, "PENDING");

        assertThat(expiry.expireOne(due, cutoff())).isEqualTo(new ExpiryOutcome(ExpiryOutcome.Result.EXPIRED, null));
        assertThat(expiry.expireOne(due, cutoff()).result()).isEqualTo(ExpiryOutcome.Result.NOT_PENDING);
        assertThat(expiry.expireOne(recent, cutoff()).result()).isEqualTo(ExpiryOutcome.Result.NOT_DUE);
        assertThat(expiry.expireOne(fallback, cutoff()).result()).isEqualTo(ExpiryOutcome.Result.EXPIRED);
        assertThat(expiry.expireOne(noTime, cutoff()).result()).isEqualTo(ExpiryOutcome.Result.NOT_DUE);
        assertThat(expiry.expireOne(reviewed, cutoff())).isEqualTo(new ExpiryOutcome(ExpiryOutcome.Result.NEEDS_REVIEW, completed));
        assertThat(expiry.expireOne(legacy, cutoff())).isEqualTo(new ExpiryOutcome(ExpiryOutcome.Result.EXPIRED, legacyPayment));

        assertThat(state(due)).isEqualTo("CANCELED|UNPAID_EXPIRED|2");
        assertThat(state(recent)).isEqualTo("PENDING|-|0");
        assertThat(state(reviewed)).isEqualTo("PENDING|-|0");
        assertThat(jdbc.queryForObject("SELECT status FROM payment WHERE id = ?", String.class, legacyPayment)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_cancel WHERE payment_id = ?", Integer.class, legacyPayment)).isZero();
    }

    @Test
    void lockWaitTimeoutFailsTheCallAndPoolConnectionsGetDefaultWaitBack() throws Exception {
        long id = pending(minutesAgoUtc(20), minutesAgoUtc(20));
        int globalWait = jdbc.queryForObject("SELECT @@GLOBAL.innodb_lock_wait_timeout", Integer.class);

        try (Connection holder = dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try (Statement statement = holder.createStatement()) {
                statement.executeQuery("SELECT id FROM reservation WHERE id = " + id + " FOR UPDATE").close();
            }
            assertThatThrownBy(() -> expiry.expireOne(id, cutoff())).satisfies(e -> assertThat(LockFailures.isLockFailure(e)).isTrue());
            holder.rollback();
        }

        assertThat(state(id)).isEqualTo("PENDING|-|0");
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
}
