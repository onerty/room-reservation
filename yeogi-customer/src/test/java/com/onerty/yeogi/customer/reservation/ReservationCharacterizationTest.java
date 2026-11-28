package com.onerty.yeogi.customer.reservation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 변경 전 특성 테스트(NFR8, NFR8.5, NFR8.7). 예약 생성의 현재 동작(기준선 RS1, RS4, 객실 없는 날짜)을 고정합니다.
 * U4 변경 전 코드에서 작성해 통과시켰고, 변경 뒤에도 그대로 통과해야 합니다. 실제 MySQL 검증 스키마가 필요합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReservationCharacterizationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer issuer;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;

    private ReservationTestFixture fx;

    @BeforeEach
    void setUp() {
        fx = ReservationTestFixture.create(jdbc);
    }

    private MvcResult reserve(String body) throws Exception {
        return mvc.perform(ReservationTestFixture.reservation(issuer, body)).andReturn();
    }

    @Test
    void twoNightReservationIsPendingWithRoomsLinkedAndStockDecremented() throws Exception {
        LocalDate in = fx.baseDate;
        LocalDate out = in.plusDays(2);
        fx.open(in, 2, 2);
        fx.open(in.plusDays(1), 2, 2);

        MvcResult result = reserve(fx.body(fx.userId, in, out));

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
        long id = data.get("reservationId").asLong();
        assertThat(data.get("checkIn").asText()).isEqualTo(in.toString());
        assertThat(data.get("checkOut").asText()).isEqualTo(out.toString());
        assertThat(data.get("guestCount").asInt()).isEqualTo(2);
        assertThat(data.get("totalPrice").asInt()).isEqualTo(2 * ReservationTestFixture.PRICE_PER_NIGHT);
        assertThat(data.get("status").asText()).isEqualTo("PENDING");
        assertThat(data.get("roomTypeId").asLong()).isEqualTo(fx.roomTypeId);
        assertThat(data.get("userId").asLong()).isEqualTo(fx.userId);
        assertThat(data.size()).isEqualTo(8);
        assertThat(jdbc.queryForObject("SELECT status FROM reservation WHERE id = ?", String.class, id)).isEqualTo("PENDING");
        assertThat(fx.linkedRooms(id)).isEqualTo(2);
        assertThat(fx.stock(in)).isEqualTo(1);
        assertThat(fx.stock(in.plusDays(1))).isEqualTo(1);
    }

    @Test
    void unknownRoomTypeIs404R0001WithoutChanges() throws Exception {
        LocalDate in = fx.baseDate;
        fx.open(in, 2, 2);
        String body = "{\"userId\":" + fx.userId + ",\"roomTypeId\":" + Long.MAX_VALUE + ",\"checkIn\":\"" + in
                + "\",\"checkOut\":\"" + in.plusDays(1) + "\",\"guestCount\":2}";

        MvcResult result = reserve(body);

        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        JsonNode error = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(error.get("meta").get("code").asText()).isEqualTo("r0001");
        assertThat(error.get("message").asText()).isEqualTo("존재하지 않는 RoomType입니다.");
        assertThat(fx.stock(in)).isEqualTo(2);
        assertThat(fx.reservations(in)).isZero();
    }

    @Test
    void dateWithoutAvailableRoomIs404R0002WithoutChanges() throws Exception {
        LocalDate in = fx.baseDate;
        fx.open(in, 0, 1);

        MvcResult result = reserve(fx.body(fx.userId, in, in.plusDays(1)));

        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        JsonNode error = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(error.get("meta").get("code").asText()).isEqualTo("r0002");
        assertThat(error.get("message").asText()).isEqualTo("해당 날짜에 대한 재고가 없습니다.");
        assertThat(fx.stock(in)).isEqualTo(1);
        assertThat(fx.reservations(in)).isZero();
    }
}
