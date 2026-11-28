package com.onerty.yeogi.customer.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 결제·취소의 변경 전 특성 테스트(U5 NFR8.14, BR6.1). 지금 동작을 고정합니다.
 *
 * <p>U5에서 의도해서 바뀌는 동작은 "U5에서 바뀜"으로 표시했습니다. 변경 전 커밋(869ccbb)에서는 그 자리에 옛 값을 단정해
 * 통과했고(6/6), 변경 뒤에는 표시한 단정만 새 동작으로 바꿨습니다. 나머지는 그대로입니다. 실제 MySQL 검증 스키마가 필요합니다.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class PaymentCharacterizationTest {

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

    @Test
    void exactAmountPaysWithSameResponseShape() throws Exception {
        long id = t.reservation();

        MvcResult result = t.pay(id, 100_000);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode data = t.body(result).get("data");
        assertThat(data.get("amount").asInt()).isEqualTo(100_000);
        assertThat(data.get("reservationId").asLong()).isEqualTo(id);
        assertThat(data.get("id").asLong()).isPositive();
        assertThat(data.get("paidAt").isNull()).isFalse();
        assertThat(data.size()).isEqualTo(4);
        assertThat(t.state(id)).isEqualTo("RESERVED|COMPLETED|rooms=2|cancel=0");
    }

    @Test
    void amountMismatchIs400R0003() throws Exception {
        long id = t.reservation();

        MvcResult result = t.pay(id, 1);

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(t.code(result)).isEqualTo("r0003");
        // U5에서 바뀜: 변경 전에는 FAILED 결제 행이 예약에 연결됐습니다(PENDING|FAILED). 이제 결제 시도만 남습니다.
        assertThat(t.state(id)).isEqualTo("PENDING|-|rooms=2|cancel=0");
    }

    @Test
    void alreadyPaidReservationIs409R0002() throws Exception {
        long id = t.reservation();
        t.pay(id, 100_000);

        MvcResult again = t.pay(id, 100_000);

        assertThat(again.getResponse().getStatus()).isEqualTo(409);
        assertThat(t.code(again)).isEqualTo("r0002");
        assertThat(t.state(id)).isEqualTo("RESERVED|COMPLETED|rooms=2|cancel=0");
    }

    @Test
    void cancelBeforePaymentIs400R0004() throws Exception {
        long id = t.reservation();

        MvcResult result = t.cancel(id);

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(t.code(result)).isEqualTo("r0004");
        assertThat(t.state(id)).isEqualTo("PENDING|-|rooms=2|cancel=0");
    }

    @Test
    void cancelAfterPaymentRespondsWithSameShape() throws Exception {
        long id = t.reservation();
        t.pay(id, 100_000);
        int stockBefore = t.stockOf(id);

        MvcResult result = t.cancel(id);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(t.body(result).get("data").get("reservationId").asLong()).isEqualTo(id);
        assertThat(t.body(result).get("data").size()).isEqualTo(1);
        // U5에서 바뀜: 변경 전에는 트랜잭션이 없어 취소가 DB에 반영되지 않았습니다(RESERVED|COMPLETED, 기준선 PY2).
        // 이제 예약·결제가 CANCELED, 객실 해제, 환불 기록 1건이고 재고가 숙박일(2박)마다 1 돌아옵니다.
        assertThat(t.state(id)).isEqualTo("CANCELED|CANCELED|rooms=0|cancel=1");
        assertThat(t.stockOf(id)).isEqualTo(stockBefore + 2);
    }

    @Test
    void rePaymentAfterMismatch() throws Exception {
        long id = t.reservation();
        t.pay(id, 1);

        MvcResult retry = t.pay(id, 100_000);

        // U5에서 바뀜: 변경 전에는 FAILED 행이 유일 키를 차지해 500이었습니다(기준선 PY3). 이제 200입니다.
        assertThat(retry.getResponse().getStatus()).isEqualTo(200);
        assertThat(t.state(id)).isEqualTo("RESERVED|COMPLETED|rooms=2|cancel=0");
    }
}
