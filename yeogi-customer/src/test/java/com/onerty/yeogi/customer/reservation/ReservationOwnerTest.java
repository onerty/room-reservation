package com.onerty.yeogi.customer.reservation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.identity.token.TokenType;
import com.onerty.yeogi.customer.reservation.dto.CreateReservationRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * #63 예약 생성은 인증이 필요하고, 예약자는 토큰의 회원입니다. 본문 userId는 생략할 수 있고, 다르면 403(r0007).
 * 실제 MySQL 검증 스키마와 Redis가 필요합니다. 테스트가 만든 Redis 키만 지웁니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReservationOwnerTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private TokenIssuer issuer;
    @Autowired
    private StringRedisTemplate redis;

    private final List<String> redisKeys = new ArrayList<>();
    private ReservationTestFixture fx;
    private LocalDate in;

    @BeforeEach
    void setUp() {
        fx = ReservationTestFixture.create(jdbc);
        in = fx.baseDate;
        fx.open(in, 2, 2);
    }

    @AfterEach
    void cleanRedis() {
        redis.delete(redisKeys);
    }

    private String token(long user) {
        return issuer.issueAccess(TokenType.CUSTOMER, user, null);
    }

    private String body(String userIdField) {
        return "{" + userIdField + "\"roomTypeId\":" + fx.roomTypeId + ",\"checkIn\":\"" + in + "\",\"checkOut\":\""
                + in.plusDays(1) + "\",\"guestCount\":2}";
    }

    private MvcResult reserve(String authorization, String body) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/reservation").contentType(MediaType.APPLICATION_JSON).content(body);
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return mvc.perform(request).andReturn();
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private long ownerOf(long reservationId) {
        return jdbc.queryForObject("SELECT user_id FROM reservation WHERE id = ?", Long.class, reservationId);
    }

    private void assertNothingReserved() {
        assertThat(fx.reservations(in)).isZero();
        assertThat(fx.stock(in)).isEqualTo(2);
        assertThat(fx.linkedRooms(in)).isZero();
    }

    @Test
    void ownerComesFromTokenWhenBodyUserMatches() throws Exception {
        MvcResult result = reserve("Bearer " + token(fx.userId), body("\"userId\":" + fx.userId + ","));

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode data = json(result).get("data");
        assertThat(data.get("userId").asLong()).isEqualTo(fx.userId); // 응답 형식 그대로
        assertThat(ownerOf(data.get("reservationId").asLong())).isEqualTo(fx.userId);
        assertThat(fx.stock(in)).isEqualTo(1);
    }

    @Test
    void bodyUserIdMayBeOmittedOrNull() throws Exception {
        MvcResult omitted = reserve("Bearer " + token(fx.userId), body(""));
        assertThat(omitted.getResponse().getStatus()).isEqualTo(200);
        assertThat(ownerOf(json(omitted).get("data").get("reservationId").asLong())).isEqualTo(fx.userId);

        MvcResult nullUser = reserve("Bearer " + token(fx.userId), body("\"userId\":null,"));
        assertThat(nullUser.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(nullUser).get("data").get("userId").asLong()).isEqualTo(fx.userId);
        assertThat(fx.stock(in)).isZero();
    }

    @Test
    void otherMembersIdInBodyIsRejectedWith403() throws Exception {
        long other = fx.newUser();
        for (String userId : List.of(Long.toString(other), "0", "-1", Long.toString(Long.MAX_VALUE))) {
            MvcResult result = reserve("Bearer " + token(fx.userId), body("\"userId\":" + userId + ","));
            assertThat(result.getResponse().getStatus()).as(userId).isEqualTo(403);
            assertThat(json(result).get("meta").get("code").asText()).isEqualTo("r0007");
        }
        assertNothingReserved();
    }

    @Test
    void missingOrInvalidTokenIs401WithoutChanges() throws Exception {
        String asOwner = body("\"userId\":" + fx.userId + ",");
        for (String authorization : java.util.Arrays.asList(null, "Bearer not-a-jwt", token(fx.userId),
                "Bearer " + issuer.issueRefresh(fx.userId), "Bearer " + issuer.issueAccess(TokenType.HOST, fx.userId, 1L))) {
            MvcResult result = reserve(authorization, asOwner);
            assertThat(result.getResponse().getStatus()).as(String.valueOf(authorization)).isEqualTo(401);
            assertThat(json(result).get("meta").get("code").asText()).isEqualTo("b0003");
        }
        assertNothingReserved();
    }

    @Test
    void loggedOutTokenIs401() throws Exception {
        String at = token(fx.userId);
        redisKeys.add(at);
        redisKeys.add("logout:refresh:" + fx.userId);
        assertThat(mvc.perform(delete("/api/users/v1/auth/token").header("Authorization", "Bearer " + at))
                .andReturn().getResponse().getStatus()).isEqualTo(200);

        MvcResult result = reserve("Bearer " + at, body(""));
        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(json(result).get("meta").get("code").asText()).isEqualTo("b0007");
        assertNothingReserved();
    }

    @Test
    void paymentPathNowRequiresToken() throws Exception {
        // #63 당시에는 결제가 인증 없이 열려 있었습니다. U5부터 결제·취소도 토큰이 필요합니다(C6, 본인 확인은 PaymentAuthorizationTest).
        int status = mvc.perform(post("/api/payment").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reservationId\":" + Long.MAX_VALUE + ",\"amount\":1}")).andReturn().getResponse().getStatus();
        assertThat(status).isEqualTo(401);
    }

    @Test
    void forUserKeepsOtherFieldsAndRejectsMismatch() {
        CreateReservationRequest request = new CreateReservationRequest(null, 3L, in, in.plusDays(2), 2);
        assertThat(request.forUser(7L)).isEqualTo(new CreateReservationRequest(7L, 3L, in, in.plusDays(2), 2));
        assertThat(new CreateReservationRequest(7L, 3L, in, in.plusDays(2), 2).forUser(7L).userId()).isEqualTo(7L);
        assertThatThrownBy(() -> new CreateReservationRequest(8L, 3L, in, in.plusDays(2), 2).forUser(7L))
                .isInstanceOfSatisfying(YeogiException.class,
                        e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.RESERVATION_USER_MISMATCH));
    }
}
