package com.onerty.yeogi.batch.reservation;

import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * U6 만료 시험 도구. 호스트 있는 숙소의 객실 유형 하나와 고객 한 명을 만들고, 2박 PENDING 예약을 JDBC로 직접 넣습니다
 * (객실 연결과 재고 차감까지 예약 생성 뒤 상태 그대로). 시각 열은 UTC 원시 값으로 넣습니다. 데이터는 격리 스키마와 함께 지워집니다.
 */
final class ExpiryFixture {

    static final int PRICE_PER_NIGHT = 50_000;

    final JdbcTemplate jdbc;
    final long hostId;
    final long accommodationId;
    final long roomTypeId;
    final long userId;
    private LocalDate next;

    private ExpiryFixture(JdbcTemplate jdbc, long hostId, long accommodationId, long roomTypeId, long userId, LocalDate base) {
        this.jdbc = jdbc;
        this.hostId = hostId;
        this.accommodationId = accommodationId;
        this.roomTypeId = roomTypeId;
        this.userId = userId;
        this.next = base;
    }

    static ExpiryFixture create(JdbcTemplate jdbc) {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        long hostId = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);
        jdbc.update("INSERT INTO host (host_id, business_name) VALUES (?, 'u6')", hostId);
        jdbc.update("INSERT INTO accommodation (name, location, host_id) VALUES (?, 'seoul', ?)", "u6-" + tag, hostId);
        long accommodationId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO room_type (name, capacity, price_per_night, description, accommodation_id) VALUES (?, 2, ?, 'u6', ?)",
                "std-" + tag, PRICE_PER_NIGHT, accommodationId);
        long roomTypeId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO users (nickname, user_identifier, user_password, user_type) VALUES (?, ?, 'x', 0)",
                "u6" + tag, tag + "@u6.test");
        long userId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        LocalDate base = LocalDate.of(2031, 1, 1).plusDays(ThreadLocalRandom.current().nextInt(0, 20_000));
        return new ExpiryFixture(jdbc, hostId, accommodationId, roomTypeId, userId, base);
    }

    /** 2박 PENDING 예약. 객실 2개(각 날짜 1개)를 연결하고 재고를 날짜마다 2→1로 둡니다. 시각은 UTC 원시 값입니다. */
    long pending(LocalDateTime createdAtUtc, LocalDateTime updatedAtUtc) {
        LocalDate in = next;
        next = next.plusDays(3);
        jdbc.update("INSERT INTO reservation (check_in, check_out, guest_count, total_price, status, user_id, room_type_id, "
                        + "accommodation_id, host_id, created_at, updated_at, version) VALUES (?, ?, 2, ?, 'PENDING', ?, ?, ?, ?, ?, ?, 0)",
                in, in.plusDays(2), PRICE_PER_NIGHT * 2, userId, roomTypeId, accommodationId, hostId, createdAtUtc, updatedAtUtc);
        long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        for (LocalDate night = in; night.isBefore(in.plusDays(2)); night = night.plusDays(1)) {
            jdbc.update("INSERT INTO room (id, date, floor, room_number, status, room_type_id, reservation_id) "
                    + "VALUES (?, ?, '1', '101', 'RESERVED', ?, ?)", UUID.randomUUID().toString(), night, roomTypeId, id);
            jdbc.update("INSERT INTO room (id, date, floor, room_number, status, room_type_id) VALUES (?, ?, '1', '102', 'AVAILABLE', ?)",
                    UUID.randomUUID().toString(), night, roomTypeId);
            jdbc.update("INSERT INTO room_type_stock (date, room_type_id, stock) VALUES (?, ?, 1)", night, roomTypeId);
        }
        return id;
    }

    long pending(LocalDateTime createdAndUpdatedUtc) {
        return pending(createdAndUpdatedUtc, createdAndUpdatedUtc);
    }

    /** 상태 | 연결된 객실 수 | 숙박일 재고 | cancel_type */
    String state(long reservationId) {
        return jdbc.queryForObject("SELECT CONCAT(r.status, '|rooms=', (SELECT COUNT(*) FROM room m WHERE m.reservation_id = r.id), "
                + "'|stock=', (SELECT GROUP_CONCAT(s.stock ORDER BY s.date) FROM room_type_stock s WHERE s.room_type_id = r.room_type_id "
                + "AND s.date >= r.check_in AND s.date < r.check_out), '|', IFNULL(r.cancel_type, '-')) FROM reservation r WHERE r.id = ?",
                String.class, reservationId);
    }

    int events(long reservationId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM settlement_event WHERE JSON_EXTRACT(payload, '$.reservationId') = ?",
                Integer.class, reservationId);
    }

    static LocalDateTime utcNowMinusMinutes(long minutes) {
        return LocalDateTime.now(java.time.ZoneOffset.UTC).minusMinutes(minutes);
    }

    /** 예약에 결제 행 하나를 연결합니다. */
    long payment(long reservationId, String status) {
        jdbc.update("INSERT INTO payment (amount, paid_at, status, reservation_id) VALUES (?, ?, ?, ?)", PRICE_PER_NIGHT * 2,
                "PENDING".equals(status) ? null : LocalDateTime.of(2026, 1, 1, 0, 0), status, reservationId);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    /** 사건 유형:원인 목록(순번 순). */
    String eventTypes(long reservationId) {
        return jdbc.queryForObject("SELECT GROUP_CONCAT(CONCAT(event_type, IFNULL(CONCAT(':', JSON_UNQUOTE(JSON_EXTRACT(payload, "
                + "'$.cause'))), '')) ORDER BY sequence) FROM settlement_event WHERE JSON_EXTRACT(payload, '$.reservationId') = ?",
                String.class, reservationId);
    }

    /** 다른 연결에서 행을 잡아 두는 질의를 실행합니다(커밋하지 않음). */
    static void hold(java.sql.Connection connection, String sql) throws java.sql.SQLException {
        connection.setAutoCommit(false);
        try (java.sql.Statement statement = connection.createStatement()) {
            statement.executeQuery(sql).close();
        }
    }

    /** UTC 순간을 엔티티·질의에 넘기는 JVM 시간대 값으로 바꿉니다. */
    static LocalDateTime jvm(java.time.Instant instant) {
        return LocalDateTime.ofInstant(instant, java.time.ZoneId.systemDefault());
    }

    static java.time.Instant utc(LocalDateTime utcRaw) {
        return utcRaw.toInstant(java.time.ZoneOffset.UTC);
    }

    /**
     * 이 시험 도구가 만든 PENDING 예약을 닫아, 공유 검증 스키마에서 다음 실행의 대상(확인 필요 건 포함)으로 남지 않게 합니다.
     * 상태만 CANCELED로 바꾸고 객실·재고·cancel_type은 그대로 둡니다. 시험 전용 객실 유형의 행이라 다른 시험에 영향이 없습니다.
     */
    void closeLeftovers() {
        jdbc.update("UPDATE reservation SET status = 'CANCELED' WHERE room_type_id = ? AND status = 'PENDING'", roomTypeId);
    }
}
