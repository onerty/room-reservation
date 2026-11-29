package com.onerty.yeogi.batch.backfill;

import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * U7 초기 반영 시험 도구. 이전 데이터(예약·결제·환불)를 JDBC로 직접 넣습니다. 시각 열은 UTC 원시 값입니다.
 * 시험용 운영 시작 시각은 2020년이라 다른 시험의 결제가 대상에 들어오지 않습니다. {@link #cleanUp}이 자기 행을 지웁니다.
 */
final class BackfillFixture {

    static final String STARTED_AT = "2020-06-15T00:00:00Z";
    static final Instant T = Instant.parse(STARTED_AT);
    static final BackfillWindow WINDOW = new BackfillWindow(T);
    static final LocalDateTime PAID = LocalDateTime.of(2020, 5, 10, 3, 0);
    static final LocalDateTime BEFORE_T = LocalDateTime.of(2020, 6, 1, 0, 0);
    static final LocalDateTime AFTER_T = LocalDateTime.of(2020, 6, 20, 0, 0);
    static final int PRICE = 100_000;

    final JdbcTemplate jdbc;
    final long hostId;
    final long accommodationId;
    final long roomTypeId;
    final long userId;
    final String nickname;
    private final List<Long> created = new ArrayList<>();

    private BackfillFixture(JdbcTemplate jdbc, long hostId, long accommodationId, long roomTypeId, long userId, String nickname) {
        this.jdbc = jdbc;
        this.hostId = hostId;
        this.accommodationId = accommodationId;
        this.roomTypeId = roomTypeId;
        this.userId = userId;
        this.nickname = nickname;
    }

    static BackfillFixture create(JdbcTemplate jdbc) {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        long hostId = host(jdbc);
        jdbc.update("INSERT INTO accommodation (name, location, host_id) VALUES (?, 'seoul', ?)", "u7-" + tag, hostId);
        long accommodationId = lastId(jdbc);
        long roomTypeId = roomType(jdbc, accommodationId);
        jdbc.update("INSERT INTO users (nickname, user_identifier, user_password, user_type) VALUES (?, ?, 'x', 0)",
                "u7" + tag, tag + "@u7.test");
        return new BackfillFixture(jdbc, hostId, accommodationId, roomTypeId, lastId(jdbc), "u7" + tag);
    }

    static long host(JdbcTemplate jdbc) {
        long hostId = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);
        jdbc.update("INSERT INTO host (host_id, business_name) VALUES (?, 'u7')", hostId);
        return hostId;
    }

    static long roomType(JdbcTemplate jdbc, Long accommodationId) {
        jdbc.update("INSERT INTO room_type (name, capacity, price_per_night, description, accommodation_id) VALUES ('u7', 2, ?, 'u7', ?)",
                PRICE, accommodationId);
        return lastId(jdbc);
    }

    private static long lastId(JdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    final class Legacy {
        private String status = "RESERVED";
        private String cancelType;
        private LocalDate checkOut = LocalDate.of(2020, 7, 10);
        private int total = PRICE;
        private Long snapshotAccommodation;
        private Long snapshotHost;
        private Long roomType = roomTypeId;
        private String paymentStatus = "COMPLETED";
        private int amount = PRICE;
        private LocalDateTime paidAt = PAID;
        private final List<Object[]> refunds = new ArrayList<>();

        Legacy status(String value) {
            status = value;
            return this;
        }

        Legacy cancelType(String value) {
            cancelType = value;
            return this;
        }

        Legacy checkOut(LocalDate value) {
            checkOut = value;
            return this;
        }

        Legacy snapshot(Long accommodation, Long host) {
            snapshotAccommodation = accommodation;
            snapshotHost = host;
            return this;
        }

        Legacy roomType(Long value) {
            roomType = value;
            return this;
        }

        /** {@code value}가 null이면 결제가 없습니다. */
        Legacy payment(String value) {
            paymentStatus = value;
            return this;
        }

        Legacy paidAt(LocalDateTime value) {
            paidAt = value;
            return this;
        }

        Legacy amount(int value) {
            amount = value;
            return this;
        }

        Legacy refund(int value, LocalDateTime canceledAt) {
            refunds.add(new Object[]{value, canceledAt});
            return this;
        }

        long create() {
            jdbc.update("INSERT INTO reservation (check_in, check_out, guest_count, total_price, status, cancel_type, user_id, "
                            + "room_type_id, accommodation_id, host_id, created_at, updated_at, version) VALUES (?, ?, 2, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
                    checkOut.minusDays(2), checkOut, total, status, cancelType, userId, roomType, snapshotAccommodation, snapshotHost,
                    PAID, PAID);
            long id = lastId(jdbc);
            created.add(id);
            if (paymentStatus != null) {
                jdbc.update("INSERT INTO payment (amount, paid_at, status, reservation_id) VALUES (?, ?, ?, ?)", amount, paidAt,
                        paymentStatus, id);
                long paymentId = lastId(jdbc);
                for (Object[] refund : refunds) {
                    jdbc.update("INSERT INTO payment_cancel (refund_amount, canceled_at, reason, payment_id) VALUES (?, ?, 'u7', ?)",
                            refund[0], refund[1], paymentId);
                }
            }
            return id;
        }
    }

    Legacy legacy() {
        return new Legacy();
    }

    /** CANCELED·CANCELED와 환불 한 건(T 전이면 CONFIRMED 대상). */
    Legacy canceled(LocalDateTime canceledAt) {
        return legacy().status("CANCELED").payment("CANCELED").refund(PRICE, canceledAt);
    }

    long paymentId(long reservationId) {
        return jdbc.queryForObject("SELECT id FROM payment WHERE reservation_id = ?", Long.class, reservationId);
    }

    /** 결제 완료 사건(U5가 기록했을 사건)을 넣습니다. */
    void paymentEvent(long reservationId, String type) {
        jdbc.update("INSERT INTO settlement_event (event_id, event_type, aggregate_type, aggregate_id, occurred_at, payload) "
                + "VALUES (?, ?, 'PAYMENT', ?, '2020-05-10 03:00:00', '{}')", UUID.randomUUID().toString(), type, paymentId(reservationId));
    }

    /** U5 결제가 남겼을 결제 완료 사건(계약 C2 본문). */
    void paymentEventWithPayload(long reservationId, long host, long accommodation, LocalDate checkOut, LocalDateTime paidAtUtc) {
        long paymentId = paymentId(reservationId);
        jdbc.update("INSERT INTO settlement_event (event_id, event_type, aggregate_type, aggregate_id, occurred_at, payload) VALUES (?, "
                        + "'PAYMENT_COMPLETED', 'PAYMENT', ?, ?, JSON_OBJECT('reservationId', ?, 'accommodationId', ?, 'hostId', ?, "
                        + "'checkOutDate', ?, 'paymentId', ?, 'amount', ?, 'paidAt', ?))", UUID.randomUUID().toString(), paymentId, paidAtUtc,
                reservationId, accommodation, host, checkOut.toString(), paymentId, PRICE, paidAtUtc.toInstant(ZoneOffset.UTC).toString());
    }

    /** 다른 연결에서 U5 취소와 같은 순서(예약 행 잠금 → 결제·예약 CANCELED → 환불 기록)로 바꿉니다. */
    static void cancelLikeU5(java.sql.Connection connection, long reservationId, LocalDateTime canceledAtUtc) throws java.sql.SQLException {
        try (java.sql.Statement statement = connection.createStatement()) {
            statement.executeQuery("SELECT id FROM reservation WHERE id = " + reservationId + " FOR UPDATE").close();
            statement.executeUpdate("UPDATE payment SET status = 'CANCELED' WHERE reservation_id = " + reservationId);
            statement.executeUpdate("UPDATE reservation SET status = 'CANCELED', cancel_type = 'CUSTOMER_CANCEL', version = version + 1 "
                    + "WHERE id = " + reservationId);
            statement.executeUpdate("INSERT INTO payment_cancel (refund_amount, canceled_at, reason, cancel_type, payment_id) "
                    + "SELECT amount, '" + java.sql.Timestamp.valueOf(canceledAtUtc) + "', 'u7', 'CUSTOMER_CANCEL', id FROM payment "
                    + "WHERE reservation_id = " + reservationId);
        }
    }

    int events(long reservationId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM settlement_event WHERE event_type = 'SETTLEMENT_BACKFILLED' "
                + "AND aggregate_type = 'RESERVATION' AND aggregate_id = ?", Integer.class, reservationId);
    }

    /** 사건 본문의 한 값. 없으면 null, JSON null이면 문자열 {@code null}. */
    String payload(long reservationId, String path) {
        return jdbc.queryForObject("SELECT JSON_UNQUOTE(JSON_EXTRACT(payload, ?)) FROM settlement_event WHERE "
                + "event_type = 'SETTLEMENT_BACKFILLED' AND aggregate_id = ?", String.class, "$." + path, reservationId);
    }

    /** 상태|사유 */
    String judged(long reservationId) {
        return payload(reservationId, "attribution.status") + "|" + payload(reservationId, "attribution.issues");
    }

    long lastSequence() {
        return jdbc.queryForObject("SELECT COALESCE(MAX(sequence), 0) FROM settlement_event", Long.class);
    }

    /** 순번 하나를 써서 다음 순번을 확인합니다. 넣고 지우므로 그 순번은 빈틈이 됩니다(격리 스키마 시험 전용). */
    long probeSequence() {
        String eventId = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO settlement_event (event_id, event_type, aggregate_type, aggregate_id, occurred_at, payload) "
                + "VALUES (?, 'RESERVATION_EXPIRED', 'RESERVATION', 1, '2020-01-01', '{}')", eventId);
        long sequence = jdbc.queryForObject("SELECT sequence FROM settlement_event WHERE event_id = ?", Long.class, eventId);
        jdbc.update("DELETE FROM settlement_event WHERE event_id = ?", eventId);
        return sequence;
    }

    /** 초기 반영 사건의 순번. */
    long sequence(long reservationId) {
        return jdbc.queryForObject("SELECT sequence FROM settlement_event WHERE event_type = 'SETTLEMENT_BACKFILLED' "
                + "AND aggregate_id = ?", Long.class, reservationId);
    }

    /** 예약·결제·환불 행의 값(행 불변 확인). */
    List<String> rows() {
        List<String> rows = new ArrayList<>();
        for (long id : created) {
            rows.add(jdbc.queryForList("SELECT * FROM reservation WHERE id = ?", id).toString());
            rows.add(jdbc.queryForList("SELECT * FROM payment WHERE reservation_id = ?", id).toString());
            rows.add(jdbc.queryForList("SELECT c.* FROM payment_cancel c JOIN payment p ON p.id = c.payment_id WHERE p.reservation_id = ?",
                    id).toString());
        }
        return rows;
    }

    void cleanUp() {
        for (long id : created) {
            jdbc.update("DELETE FROM settlement_event WHERE aggregate_type = 'RESERVATION' AND aggregate_id = ?", id);
            jdbc.update("DELETE FROM settlement_event WHERE aggregate_type = 'PAYMENT' AND aggregate_id IN "
                    + "(SELECT id FROM payment WHERE reservation_id = ?)", id);
            jdbc.update("DELETE c FROM payment_cancel c JOIN payment p ON p.id = c.payment_id WHERE p.reservation_id = ?", id);
            jdbc.update("DELETE FROM payment WHERE reservation_id = ?", id);
        }
        created.clear();
    }

    static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
