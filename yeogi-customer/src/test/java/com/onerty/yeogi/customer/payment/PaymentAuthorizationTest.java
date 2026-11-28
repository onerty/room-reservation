package com.onerty.yeogi.customer.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 결제·취소 본인 확인(U5 BR1.1, 계약 C6, NFR7.46). 요청자는 토큰의 회원이고, 남의 예약은 아무것도 바꾸지 않습니다. */
@SpringBootTest
@AutoConfigureMockMvc
class PaymentAuthorizationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer issuer;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;

    private PaymentTestSupport t;

    @BeforeEach
    void setUp() {
        t = new PaymentTestSupport(mvc, issuer, jdbc, objectMapper);
    }

    private int attempts(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempt WHERE reservation_id = ?", Integer.class, id);
    }

    @Test
    void paymentWithoutTokenIs401AndChangesNothing() throws Exception {
        long id = t.reservation();

        MvcResult result = t.pay(id, 100_000, null);

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(t.state(id)).isEqualTo("PENDING|-|rooms=2|cancel=0");
        assertThat(attempts(id)).isZero();
    }

    @Test
    void cancelWithoutTokenIs401AndChangesNothing() throws Exception {
        long id = t.reservation();
        t.pay(id, 100_000);

        MvcResult result = t.cancel(id, "{\"reservationId\":" + id + "}", null);

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(t.state(id)).isEqualTo("RESERVED|COMPLETED|rooms=2|cancel=0");
    }

    @Test
    void malformedTokenIs401() throws Exception {
        long id = t.reservation();

        assertThat(t.pay(id, 100_000, "Bearer not-a-token").getResponse().getStatus()).isEqualTo(401);
        assertThat(t.cancel(id, "{\"reservationId\":" + id + "}", "Bearer not-a-token").getResponse().getStatus()).isEqualTo(401);
        assertThat(attempts(id)).isZero();
    }

    @Test
    void otherMembersPaymentIs403P0002WithoutAttempt() throws Exception {
        long id = t.reservation();
        long other = t.fx.newUser();

        MvcResult result = t.pay(id, 100_000, t.token(other));

        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(t.code(result)).isEqualTo("p0002");
        assertThat(t.state(id)).isEqualTo("PENDING|-|rooms=2|cancel=0");
        assertThat(attempts(id)).isZero();
        assertThat(t.events(id)).isEqualTo(1);
    }

    @Test
    void otherMembersCancelIs403P0002AndKeepsPayment() throws Exception {
        long id = t.reservation();
        t.pay(id, 100_000);
        long other = t.fx.newUser();

        MvcResult result = t.cancel(id, "{\"reservationId\":" + id + "}", t.token(other));

        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(t.code(result)).isEqualTo("p0002");
        assertThat(t.state(id)).isEqualTo("RESERVED|COMPLETED|rooms=2|cancel=0");
        assertThat(t.events(id)).isEqualTo(3);
    }

    @Test
    void userIdInBodyIsIgnoredAndTokenMemberDecides() throws Exception {
        long id = t.reservation();
        long other = t.fx.newUser();

        // 남의 토큰에 예약한 회원 ID를 본문으로 보내도 403입니다.
        MvcResult forged = mvc.perform(post("/api/payment").contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", t.token(other))
                .content("{\"reservationId\":" + id + ",\"amount\":100000,\"userId\":" + t.fx.userId + "}")).andReturn();
        assertThat(forged.getResponse().getStatus()).isEqualTo(403);

        // 본인 토큰에 남의 회원 ID를 본문으로 보내도 본인으로 결제됩니다.
        MvcResult own = mvc.perform(post("/api/payment").contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", t.token(t.fx.userId))
                .content("{\"reservationId\":" + id + ",\"amount\":100000,\"userId\":" + other + "}")).andReturn();
        assertThat(own.getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT requested_by FROM payment_attempt WHERE reservation_id = ? AND result = 'SUCCEEDED'",
                Long.class, id)).isEqualTo(t.fx.userId);
    }
}
