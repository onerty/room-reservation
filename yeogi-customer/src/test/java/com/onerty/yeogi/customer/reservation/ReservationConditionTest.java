package com.onerty.yeogi.customer.reservation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.identity.token.TokenType;
import com.onerty.yeogi.customer.reservation.dto.CreateReservationRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * #64 예약 조건 검사: 필수 값 누락, 0박·역순 기간, 인원 1 미만은 400(r0008)이고 잠금·차감 전에 거부합니다.
 * 검사 순서는 인증(401) → 조건(400) → 본인 확인(403)입니다. 실제 MySQL 검증 스키마와 Redis가 필요합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReservationConditionTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private TokenIssuer issuer;

    private ReservationTestFixture fx;
    private LocalDate in;

    @BeforeEach
    void setUp() {
        fx = ReservationTestFixture.create(jdbc);
        in = fx.baseDate.plusDays(2);
        // 앞뒤 날짜까지 재고를 열어, 역순·0박 요청이 재고 없음(404)이 아니라 조건 검사로 거부되는지 봅니다.
        for (int i = -2; i <= 2; i++) {
            fx.open(in.plusDays(i), 2, 2);
        }
    }

    private String body(String roomTypeId, String checkIn, String checkOut, String guestCount) {
        StringBuilder json = new StringBuilder("{\"userId\":").append(fx.userId);
        if (roomTypeId != null) json.append(",\"roomTypeId\":").append(roomTypeId);
        if (checkIn != null) json.append(",\"checkIn\":").append(checkIn);
        if (checkOut != null) json.append(",\"checkOut\":").append(checkOut);
        if (guestCount != null) json.append(",\"guestCount\":").append(guestCount);
        return json.append("}").toString();
    }

    private String day(int offset) {
        return "\"" + in.plusDays(offset) + "\"";
    }

    private MvcResult reserve(String authorization, String body) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/reservation").contentType(MediaType.APPLICATION_JSON).content(body);
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return mvc.perform(request).andReturn();
    }

    private String bearer() {
        return "Bearer " + issuer.issueAccess(TokenType.CUSTOMER, fx.userId, null);
    }

    private String code(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("meta").get("code").asText();
    }

    private int reservationCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM reservation WHERE room_type_id = ?", Integer.class, fx.roomTypeId);
    }

    private void assertNoChanges() {
        assertThat(reservationCount()).isZero();
        for (int i = -2; i <= 2; i++) {
            assertThat(fx.stock(in.plusDays(i))).isEqualTo(2);
        }
    }

    @Test
    void oneNightForOneGuestIsTheValidMinimum() throws Exception {
        MvcResult result = reserve(bearer(), body(Long.toString(fx.roomTypeId), day(0), day(1), "1"));
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(fx.stock(in)).isEqualTo(1);
        assertThat(fx.stock(in.plusDays(1))).isEqualTo(2); // 체크아웃 날짜는 숙박하지 않음
    }

    @Test
    void invalidConditionsAre400R0008WithoutChanges() throws Exception {
        String roomType = Long.toString(fx.roomTypeId);
        List<String> bodies = List.of(
                body(roomType, day(0), day(0), "2"),    // 0박(같은 날)
                body(roomType, day(1), day(0), "2"),    // 체크아웃이 체크인보다 앞
                body(roomType, day(2), day(-2), "2"),   // 여러 날 역순
                body(roomType, day(0), day(1), "0"),    // 인원 0
                body(roomType, day(0), day(1), "-3"),   // 인원 음수
                body(null, day(0), day(1), "2"),        // 객실 유형 없음
                body(roomType, null, day(1), "2"),      // 체크인 없음
                body(roomType, day(0), null, "2"),      // 체크아웃 없음
                body(roomType, day(0), day(1), null),   // 인원 없음
                body(roomType, "null", day(1), "2"),    // 체크인 null
                body(null, null, null, null));          // 조건 모두 없음
        for (String body : bodies) {
            MvcResult result = reserve(bearer(), body);
            assertThat(result.getResponse().getStatus()).as(body).isEqualTo(400);
            assertThat(code(result)).as(body).isEqualTo("r0008");
        }
        assertNoChanges();
    }

    @Test
    void malformedValuesStayFormatErrors() throws Exception {
        MvcResult result = reserve(bearer(), body(Long.toString(fx.roomTypeId), "\"2031-02-30\"", day(1), "2"));
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(code(result)).isEqualTo("c0001"); // #49 공통 처리
        assertNoChanges();
    }

    @Test
    void checkOrderIsAuthenticationThenConditionThenOwner() throws Exception {
        String zeroNightsForOther = "{\"userId\":" + fx.newUser() + ",\"roomTypeId\":" + fx.roomTypeId
                + ",\"checkIn\":" + day(0) + ",\"checkOut\":" + day(0) + ",\"guestCount\":2}";
        String validForOther = zeroNightsForOther.replace("\"checkOut\":" + day(0), "\"checkOut\":" + day(1));

        MvcResult noToken = reserve(null, zeroNightsForOther);
        assertThat(noToken.getResponse().getStatus()).isEqualTo(401);
        assertThat(code(noToken)).isEqualTo("b0003");

        MvcResult invalidAndOther = reserve(bearer(), zeroNightsForOther);
        assertThat(invalidAndOther.getResponse().getStatus()).isEqualTo(400);
        assertThat(code(invalidAndOther)).isEqualTo("r0008");

        MvcResult validAndOther = reserve(bearer(), validForOther);
        assertThat(validAndOther.getResponse().getStatus()).isEqualTo(403);
        assertThat(code(validAndOther)).isEqualTo("r0007");
        assertNoChanges();
    }

    @Test
    void checkMethodRules() {
        LocalDate d = LocalDate.of(2031, 3, 1);
        assertThatCode(() -> new CreateReservationRequest(null, 1L, d, d.plusDays(1), 1).check()).doesNotThrowAnyException();
        assertThatCode(() -> new CreateReservationRequest(null, 1L, d, d.plusDays(30), 4).check()).doesNotThrowAnyException();
        for (CreateReservationRequest invalid : List.of(
                new CreateReservationRequest(null, 1L, d, d, 1),
                new CreateReservationRequest(null, 1L, d, d.minusDays(1), 1),
                new CreateReservationRequest(null, 1L, d, d.plusDays(1), 0),
                new CreateReservationRequest(null, null, d, d.plusDays(1), 1),
                new CreateReservationRequest(null, 1L, null, d.plusDays(1), 1),
                new CreateReservationRequest(null, 1L, d, null, 1),
                new CreateReservationRequest(null, 1L, d, d.plusDays(1), null))) {
            assertThatThrownBy(invalid::check).isInstanceOfSatisfying(YeogiException.class,
                    e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.RESERVATION_INVALID_CONDITION));
        }
    }
}
