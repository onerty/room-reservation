package com.onerty.yeogi.customer.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.identity.token.TokenType;
import com.onerty.yeogi.customer.reservation.ReservationTestFixture;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * U5 결제 시험 도구. 예약은 실제 예약 API로 만들고(U4·#63), 결제·취소는 실제 결제 API로 보냅니다.
 * 데이터는 지우지 않습니다. 검증 격리 스키마와 함께 지워집니다.
 */
final class PaymentTestSupport {

    final MockMvc mvc;
    final TokenIssuer issuer;
    final JdbcTemplate jdbc;
    final ObjectMapper json;
    final ReservationTestFixture fx;

    PaymentTestSupport(MockMvc mvc, TokenIssuer issuer, JdbcTemplate jdbc, ObjectMapper json) {
        this.mvc = mvc;
        this.issuer = issuer;
        this.jdbc = jdbc;
        this.json = json;
        this.fx = ReservationTestFixture.create(jdbc);
    }

    /** 2박 예약 하나(객실 2개·재고 2인 날짜)를 만들고 ID를 돌려줍니다. 총액은 100,000원입니다. */
    long reservation() throws Exception {
        return reservation(fx.userId);
    }

    long reservation(long user) throws Exception {
        LocalDate in = fx.baseDate.plusDays(nextOffset());
        fx.open(in, 2, 2);
        fx.open(in.plusDays(1), 2, 2);
        MvcResult result = mvc.perform(ReservationTestFixture.reservation(issuer, fx.body(user, in, in.plusDays(2)))).andReturn();
        if (result.getResponse().getStatus() != 200) {
            throw new IllegalStateException("예약 생성 실패: " + result.getResponse().getContentAsString());
        }
        return json.readTree(result.getResponse().getContentAsString()).get("data").get("reservationId").asLong();
    }

    private int offset = 0;

    private int nextOffset() {
        offset += 3;
        return offset;
    }

    String token(long user) {
        return "Bearer " + issuer.issueAccess(TokenType.CUSTOMER, user, null);
    }

    MvcResult pay(long reservationId, int amount, String authorization) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/payment").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reservationId\":" + reservationId + ",\"amount\":" + amount + "}");
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return mvc.perform(request).andReturn();
    }

    MvcResult pay(long reservationId, int amount) throws Exception {
        return pay(reservationId, amount, token(fx.userId));
    }

    MvcResult cancel(long reservationId, String body, String authorization) throws Exception {
        MockHttpServletRequestBuilder request = delete("/api/payment").contentType(MediaType.APPLICATION_JSON).content(body);
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return mvc.perform(request).andReturn();
    }

    MvcResult cancel(long reservationId) throws Exception {
        return cancel(reservationId, "{\"reservationId\":" + reservationId + "}", token(fx.userId));
    }

    JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    String code(MvcResult result) throws Exception {
        JsonNode meta = body(result).get("meta");
        return meta == null || meta.get("code") == null ? null : meta.get("code").asText();
    }

    /** 예약 상태 | 예약에 연결된 결제 상태들 | 연결된 객실 수 | 환불 기록 수 (기준선 키트 st()와 같은 모양). */
    String state(long reservationId) {
        return jdbc.queryForObject("SELECT CONCAT(r.status, '|', IFNULL((SELECT GROUP_CONCAT(p.status) FROM payment p "
                + "WHERE p.reservation_id = r.id), '-'), '|rooms=', (SELECT COUNT(*) FROM room m WHERE m.reservation_id = r.id), "
                + "'|cancel=', (SELECT COUNT(*) FROM payment_cancel c JOIN payment p ON p.id = c.payment_id "
                + "WHERE p.reservation_id = r.id)) FROM reservation r WHERE r.id = ?", String.class, reservationId);
    }

    int stockOf(long reservationId) {
        return jdbc.queryForObject("SELECT SUM(s.stock) FROM room_type_stock s JOIN reservation r ON r.room_type_id = s.room_type_id "
                + "AND s.date >= r.check_in AND s.date < r.check_out WHERE r.id = ?", Integer.class, reservationId);
    }

    int events(long reservationId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM settlement_event WHERE JSON_EXTRACT(payload, '$.reservationId') = ?",
                Integer.class, reservationId);
    }
}
