package com.onerty.yeogi.customer.reservation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.identity.token.TokenType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * #69 지난 날짜 체크인은 400(r0010), KST 오늘 체크인은 허용. 앱 컨텍스트의 실제 시계(Clock 빈 없음 → UTC 시스템 시계)로 확인합니다.
 * 어제·오늘 날짜에도 재고를 열어, 거부가 재고 없음(404)이 아니라 날짜 검사 때문인지 봅니다. 실제 MySQL 검증 스키마와 Redis가 필요합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReservationPastCheckInTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private TokenIssuer issuer;
    @Autowired
    private CheckInDatePolicy policy;

    private ReservationTestFixture fx;
    private LocalDate today;

    @BeforeEach
    void setUp() {
        fx = ReservationTestFixture.create(jdbc);
        today = policy.today();
        for (int i = -2; i <= 2; i++) {
            fx.open(today.plusDays(i), 2, 2);
        }
    }

    private String body(long user, LocalDate checkIn, LocalDate checkOut, int guests) {
        return "{\"userId\":" + user + ",\"roomTypeId\":" + fx.roomTypeId + ",\"checkIn\":\"" + checkIn
                + "\",\"checkOut\":\"" + checkOut + "\",\"guestCount\":" + guests + "}";
    }

    private MvcResult reserve(String body) throws Exception {
        return mvc.perform(post("/api/reservation").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("Authorization", "Bearer " + issuer.issueAccess(TokenType.CUSTOMER, fx.userId, null))).andReturn();
    }

    private String code(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("meta").get("code").asText();
    }

    private void assertStockUntouched(int fromOffset, int toOffset) {
        for (int i = fromOffset; i <= toOffset; i++) {
            assertThat(fx.stock(today.plusDays(i))).as("stock " + today.plusDays(i)).isEqualTo(2);
        }
    }

    @Test
    void appUsesKstToday() {
        LocalDate kstNow = LocalDate.now(ZoneId.of("Asia/Seoul"));
        assertThat(today).isIn(kstNow, kstNow.minusDays(1)); // 시험 도중 자정을 넘는 경우만 허용
    }

    @Test
    void checkInTodayIsAccepted() throws Exception {
        MvcResult result = reserve(body(fx.userId, today, today.plusDays(1), 2));
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(fx.stock(today)).isEqualTo(1);
    }

    @Test
    void checkInTomorrowIsAccepted() throws Exception {
        assertThat(reserve(body(fx.userId, today.plusDays(1), today.plusDays(2), 1)).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void pastCheckInIs400R0010WithoutChanges() throws Exception {
        for (LocalDate[] stay : new LocalDate[][]{
                {today.minusDays(1), today},            // 어제 체크인, 오늘 체크아웃
                {today.minusDays(1), today.plusDays(1)}, // 어제부터 오늘 밤까지
                {today.minusDays(2), today.minusDays(1)}}) {
            MvcResult result = reserve(body(fx.userId, stay[0], stay[1], 2));
            assertThat(result.getResponse().getStatus()).as(stay[0] + "~" + stay[1]).isEqualTo(400);
            assertThat(code(result)).isEqualTo("r0010");
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reservation WHERE room_type_id = ?", Integer.class,
                fx.roomTypeId)).isZero();
        assertStockUntouched(-2, 2);
    }

    @Test
    void checkOrderPutsPastCheckInAfterConditionsAndBeforeOwnerAndCapacity() throws Exception {
        LocalDate yesterday = today.minusDays(1);
        // 조건 오류(0박)가 먼저
        assertThat(code(reserve(body(fx.userId, yesterday, yesterday, 2)))).isEqualTo("r0008");
        // 지난 체크인이 본인 확인보다 먼저
        MvcResult other = reserve(body(fx.newUser(), yesterday, today, 2));
        assertThat(other.getResponse().getStatus()).isEqualTo(400);
        assertThat(code(other)).isEqualTo("r0010");
        // 지난 체크인이 정원 확인보다 먼저
        assertThat(code(reserve(body(fx.userId, yesterday, today, 3)))).isEqualTo("r0010");
        assertStockUntouched(-2, 2);
    }
}
