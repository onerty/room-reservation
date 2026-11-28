package com.onerty.yeogi.customer.reservation;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventRecorder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 예약 생성 흐름(U4 BR1.1, BR1.2, BR4.2, NFR7.10, NFR7.13, NFR7.19, NFR7.23, NFR8.3). 실제 MySQL 검증 스키마와 Redis가 필요합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReservationCreateFlowTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer issuer;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private TransactionTemplate tx;
    @MockitoSpyBean
    private SettlementEventRecorder recorder;

    private ReservationTestFixture fx;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() {
        fx = ReservationTestFixture.create(jdbc);
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(ReservationService.LOGGER_NAME)).addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(ReservationService.LOGGER_NAME)).detachAppender(logs);
    }

    private MvcResult reserve(ReservationTestFixture fixture, LocalDate in, int nights) throws Exception {
        return mvc.perform(ReservationTestFixture.reservation(issuer, fixture.body(fixture.userId, in, in.plusDays(nights)))).andReturn();
    }

    private long id(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("data").get("reservationId").asLong();
    }

    @Test
    void snapshotIsStoredAndSurvivesHostChange() throws Exception {
        LocalDate in = fx.baseDate;
        fx.open(in, 2, 2);
        fx.open(in.plusDays(1), 2, 2);

        long started = System.nanoTime();
        MvcResult result = reserve(fx, in, 2);
        long millis = (System.nanoTime() - started) / 1_000_000;
        System.out.println("[perf] reservation create (2 nights): " + millis + "ms (target 1000ms, limit 10000ms)");
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(millis).isLessThan(10_000);
        long id = id(result);

        long newHost = ReservationTestFixture.newHost(jdbc);
        jdbc.update("UPDATE accommodation SET host_id = ? WHERE id = ?", newHost, fx.accommodationId);

        assertThat(jdbc.queryForObject("SELECT CONCAT(accommodation_id, '|', host_id) FROM reservation WHERE id = ?",
                String.class, id)).isEqualTo(fx.accommodationId + "|" + fx.hostId);
    }

    @Test
    void createdEventIsRecordedOnceWithContractPayload() throws Exception {
        LocalDate in = fx.baseDate;
        fx.open(in, 1, 1);
        long id = id(reserve(fx, in, 1));

        String payload = jdbc.queryForObject("SELECT payload FROM settlement_event WHERE event_type = 'RESERVATION_STATUS_CHANGED' "
                + "AND aggregate_type = 'RESERVATION' AND aggregate_id = ?", String.class, id);
        JsonNode body = objectMapper.readTree(payload);
        assertThat(body.size()).isEqualTo(4);
        assertThat(body.get("reservationId").asLong()).isEqualTo(id);
        assertThat(body.get("previousStatus").isNull()).isTrue();
        assertThat(body.get("newStatus").asText()).isEqualTo("PENDING");
        assertThat(body.get("cause").asText()).isEqualTo("CREATED");
    }

    @Test
    void accommodationWithoutHostIs409R0006WithoutChanges() throws Exception {
        ReservationTestFixture noHost = ReservationTestFixture.create(jdbc, null);
        LocalDate in = noHost.baseDate;
        noHost.open(in, 1, 1);

        MvcResult result = reserve(noHost, in, 1);

        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        JsonNode error = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(error.get("meta").get("code").asText()).isEqualTo("r0006");
        assertThat(error.get("message").asText()).isEqualTo("숙소의 호스트 정보가 없어 예약할 수 없습니다");
        assertThat(noHost.reservations(in)).isZero();
        assertThat(noHost.stock(in)).isEqualTo(1);
        assertThat(noHost.linkedRooms(in)).isZero();
    }

    @Test
    void eventFailureLeavesNoReservationStockOrRoomChange() throws Exception {
        LocalDate in = fx.baseDate;
        fx.open(in, 1, 1);
        // 기록 기능은 트랜잭션 필수(MANDATORY) 프록시 뒤에 있어, 대역 설정도 트랜잭션 안에서 합니다.
        tx.executeWithoutResult(status -> doThrow(new DataAccessResourceFailureException("outbox down")).when(recorder)
                .record(any(), any(), anyLong(), any(), any()));

        MvcResult result = reserve(fx, in, 1);

        assertThat(result.getResponse().getStatus()).isEqualTo(500);
        assertThat(fx.reservations(in)).isZero();
        assertThat(fx.stock(in)).isEqualTo(1);
        assertThat(fx.linkedRooms(in)).isZero();
    }

    @Test
    void resultLogLinesHaveIdOrReasonOnly() throws Exception {
        LocalDate in = fx.baseDate;
        fx.open(in, 1, 1);
        long id = id(reserve(fx, in, 1));
        reserve(fx, in, 1);

        assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage).containsExactly(
                "reservation.create result=success reservationId=" + id,
                "reservation.create result=rejected reason=no_stock");
        assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage)
                .noneMatch(line -> line.contains("@u4.test") || line.contains("userId"));
    }

    @Test
    void unknownUserTokenIs401WithoutChanges() throws Exception {
        // #63: 예약자는 토큰의 회원입니다. 없는 회원의 토큰은 인증되지 않아 401이고, 서비스까지 가지 않습니다.
        LocalDate in = fx.baseDate;
        fx.open(in, 1, 1);

        MvcResult result = mvc.perform(ReservationTestFixture.reservation(issuer, fx.body(Long.MAX_VALUE, in, in.plusDays(1)))).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(objectMapper.readTree(result.getResponse().getContentAsString()).get("meta").get("code").asText())
                .isEqualTo("b0003");
        assertThat(fx.stock(in)).isEqualTo(1);
    }
}
