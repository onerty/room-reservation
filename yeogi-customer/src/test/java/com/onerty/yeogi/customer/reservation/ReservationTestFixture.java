package com.onerty.yeogi.customer.reservation;

import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.identity.token.TokenType;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 예약 테스트용 데이터(U4). 테스트마다 고유한 호스트·숙소·객실 유형과 서로 다른 숙박 날짜를 만들어 재고 행이 겹치지 않게 합니다.
 * 행은 지우지 않습니다. 검증 격리 스키마와 함께 지워집니다. U5 결제 시험(`customer.payment`)도 씁니다.
 */
public final class ReservationTestFixture {

    public static final int PRICE_PER_NIGHT = 50_000;

    public final JdbcTemplate jdbc;
    public final long hostId;
    public final long accommodationId;
    public final long roomTypeId;
    public final long userId;
    /** 이 고정물이 쓸 수 있는 첫 날짜. 서로 다른 테스트가 같은 날짜를 쓰지 않도록 무작위로 정합니다. */
    public final LocalDate baseDate;

    private ReservationTestFixture(JdbcTemplate jdbc, long hostId, long accommodationId, long roomTypeId, long userId,
                                   LocalDate baseDate) {
        this.jdbc = jdbc;
        this.hostId = hostId;
        this.accommodationId = accommodationId;
        this.roomTypeId = roomTypeId;
        this.userId = userId;
        this.baseDate = baseDate;
    }

    /** 호스트 있는 숙소의 객실 유형 하나와 고객 한 명을 만듭니다. */
    public static ReservationTestFixture create(JdbcTemplate jdbc) {
        long hostId = newHost(jdbc);
        return create(jdbc, hostId);
    }

    /** {@code hostId}가 null이면 호스트 없는 숙소를 만듭니다(BR1.2 시험용). */
    public static ReservationTestFixture create(JdbcTemplate jdbc, Long hostId) {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("INSERT INTO accommodation (name, location, host_id) VALUES (?, 'seoul', ?)", "u4-" + tag, hostId);
        long accommodationId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO room_type (name, capacity, price_per_night, description, accommodation_id) "
                + "VALUES (?, 2, ?, 'u4', ?)", "std-" + tag, PRICE_PER_NIGHT, accommodationId);
        long roomTypeId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO users (nickname, user_identifier, user_password, user_type) VALUES (?, ?, 'x', 0)",
                "u4" + tag, tag + "@u4.test");
        long userId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        LocalDate base = LocalDate.of(2031, 1, 1).plusDays(ThreadLocalRandom.current().nextInt(0, 20_000));
        return new ReservationTestFixture(jdbc, hostId == null ? 0 : hostId, accommodationId, roomTypeId, userId, base);
    }

    public static long newHost(JdbcTemplate jdbc) {
        long hostId = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);
        jdbc.update("INSERT INTO host (host_id, business_name) VALUES (?, 'u4')", hostId);
        return hostId;
    }

    /** 날짜 하나에 객실 {@code rooms}개와 재고 {@code stock}을 만듭니다. */
    public void open(LocalDate date, int rooms, int stock) {
        for (int i = 0; i < rooms; i++) {
            jdbc.update("INSERT INTO room (id, date, floor, room_number, status, room_type_id) VALUES (?, ?, '1', ?, 'AVAILABLE', ?)",
                    UUID.randomUUID().toString(), date, "10" + i, roomTypeId);
        }
        jdbc.update("INSERT INTO room_type_stock (date, room_type_id, stock) VALUES (?, ?, ?)", date, roomTypeId, stock);
    }

    public long newUser() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("INSERT INTO users (nickname, user_identifier, user_password, user_type) VALUES (?, ?, 'x', 0)",
                "u4" + tag, tag + "@u4.test");
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    public String body(long user, LocalDate checkIn, LocalDate checkOut) {
        return "{\"userId\":" + user + ",\"roomTypeId\":" + roomTypeId + ",\"checkIn\":\"" + checkIn
                + "\",\"checkOut\":\"" + checkOut + "\",\"guestCount\":2}";
    }

    public int stock(LocalDate date) {
        return jdbc.queryForObject("SELECT stock FROM room_type_stock WHERE room_type_id = ? AND date = ?", Integer.class,
                roomTypeId, date);
    }

    public int reservations(LocalDate checkIn) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM reservation WHERE room_type_id = ? AND check_in = ?", Integer.class,
                roomTypeId, checkIn);
    }

    public int linkedRooms(LocalDate date) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM room WHERE room_type_id = ? AND date = ? AND reservation_id IS NOT NULL",
                Integer.class, roomTypeId, date);
    }

    public int linkedRooms(long reservationId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM room WHERE reservation_id = ?", Integer.class, reservationId);
    }

    /** 객실 하나에 예약이 둘 이상 연결된 경우를 셉니다(한 행에는 예약이 하나뿐이므로, 같은 날짜 객실 수보다 예약이 많은지로 봅니다). */
    public int reservationsWithoutRoom(LocalDate checkIn) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM reservation r WHERE r.room_type_id = ? AND r.check_in = ? "
                + "AND NOT EXISTS (SELECT 1 FROM room m WHERE m.reservation_id = r.id)", Integer.class, roomTypeId, checkIn);
    }

    private static final Pattern BODY_USER = Pattern.compile("\"userId\":(\\d+)");

    /**
     * 예약 생성 요청(#63). 예약은 인증이 필요하므로, 본문의 userId 회원으로 발급한 고객 접근 토큰을 붙입니다.
     * 본문에 userId가 없으면 토큰 없이 보냅니다.
     */
    public static MockHttpServletRequestBuilder reservation(TokenIssuer issuer, String body) {
        MockHttpServletRequestBuilder request = post("/api/reservation").contentType(MediaType.APPLICATION_JSON).content(body);
        Matcher user = BODY_USER.matcher(body);
        if (user.find()) {
            request.header("Authorization", "Bearer " + issuer.issueAccess(TokenType.CUSTOMER, Long.parseLong(user.group(1)), null));
        }
        return request;
    }
}
