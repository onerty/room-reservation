package com.onerty.yeogi.customer.reservation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.identity.token.TokenType;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * #68 예약 인원이 객실 유형 정원(capacity)을 넘으면 400(r0009). 정원과 같은 인원은 허용합니다.
 * 정원 확인은 잠그지 않고 읽은 객실 유형으로 하므로, 거부되는 요청은 재고 행을 잠그지 않습니다.
 * 고정물의 객실 유형 정원은 2명입니다. 실제 MySQL 검증 스키마와 Redis가 필요합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReservationCapacityTest {

    private static final int CAPACITY = 2;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private TokenIssuer issuer;
    @Autowired
    private HikariDataSource dataSource;

    private ReservationTestFixture fx;
    private LocalDate in;

    @BeforeEach
    void setUp() {
        fx = ReservationTestFixture.create(jdbc);
        in = fx.baseDate;
        fx.open(in, 2, 2);
        assertThat(jdbc.queryForObject("SELECT capacity FROM room_type WHERE id = ?", Integer.class, fx.roomTypeId))
                .isEqualTo(CAPACITY);
    }

    private String body(long user, Object roomTypeId, LocalDate checkOut, int guests) {
        return "{\"userId\":" + user + ",\"roomTypeId\":" + roomTypeId + ",\"checkIn\":\"" + in + "\",\"checkOut\":\""
                + checkOut + "\",\"guestCount\":" + guests + "}";
    }

    private MvcResult reserve(String body) throws Exception {
        return mvc.perform(post("/api/reservation").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("Authorization", "Bearer " + issuer.issueAccess(TokenType.CUSTOMER, fx.userId, null))).andReturn();
    }

    private String code(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("meta").get("code").asText();
    }

    @Test
    void guestsEqualToCapacityAreAccepted() throws Exception {
        MvcResult result = reserve(body(fx.userId, fx.roomTypeId, in.plusDays(1), CAPACITY));
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(objectMapper.readTree(result.getResponse().getContentAsString()).get("data").get("guestCount").asInt())
                .isEqualTo(CAPACITY);
        assertThat(fx.stock(in)).isEqualTo(1);
    }

    @Test
    void oneGuestIsAccepted() throws Exception {
        assertThat(reserve(body(fx.userId, fx.roomTypeId, in.plusDays(1), 1)).getResponse().getStatus()).isEqualTo(200);
        assertThat(fx.stock(in)).isEqualTo(1);
    }

    @Test
    void guestsOverCapacityAre400R0009WithoutChanges() throws Exception {
        for (int guests : new int[]{CAPACITY + 1, 10, Integer.MAX_VALUE}) {
            MvcResult result = reserve(body(fx.userId, fx.roomTypeId, in.plusDays(1), guests));
            assertThat(result.getResponse().getStatus()).as("guests=" + guests).isEqualTo(400);
            assertThat(code(result)).isEqualTo("r0009");
        }
        assertThat(fx.reservations(in)).isZero();
        assertThat(fx.stock(in)).isEqualTo(2);
        assertThat(fx.linkedRooms(in)).isZero();
    }

    @Test
    void overCapacityIsRejectedBeforeLockingStockRows() throws Exception {
        // 다른 연결이 재고 행을 잠근 동안에도 정원 초과 요청은 잠금을 기다리지 않고(대기 한도 3초, 409 l0001 아님) 바로 400입니다.
        try (Connection holder = dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try (Statement statement = holder.createStatement()) {
                statement.executeQuery("SELECT stock FROM room_type_stock WHERE room_type_id = " + fx.roomTypeId
                        + " AND date = '" + in + "' FOR UPDATE").close();
            }
            long started = System.nanoTime();
            MvcResult result = reserve(body(fx.userId, fx.roomTypeId, in.plusDays(1), CAPACITY + 1));
            long millis = (System.nanoTime() - started) / 1_000_000;
            holder.rollback();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(code(result)).isEqualTo("r0009");
            assertThat(millis).isLessThan(1_000);
        }
    }

    @Test
    void checkOrderPutsCapacityAfterOwnerAndRoomType() throws Exception {
        int over = CAPACITY + 1;
        // 조건 오류(0박)가 정원보다 먼저: 400 r0008
        MvcResult invalid = reserve(body(fx.userId, fx.roomTypeId, in, over));
        assertThat(code(invalid)).isEqualTo("r0008");
        // 본인 확인이 정원보다 먼저: 403 r0007
        MvcResult other = reserve(body(fx.newUser(), fx.roomTypeId, in.plusDays(1), over));
        assertThat(other.getResponse().getStatus()).isEqualTo(403);
        assertThat(code(other)).isEqualTo("r0007");
        // 객실 유형 확인이 정원보다 먼저: 404 r0001
        MvcResult unknown = reserve(body(fx.userId, Long.MAX_VALUE, in.plusDays(1), over));
        assertThat(unknown.getResponse().getStatus()).isEqualTo(404);
        assertThat(code(unknown)).isEqualTo("r0001");
        assertThat(fx.reservations(in)).isZero();
    }
}
