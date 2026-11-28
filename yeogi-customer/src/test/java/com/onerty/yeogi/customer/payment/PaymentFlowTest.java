package com.onerty.yeogi.customer.payment;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 결제·취소 흐름(U5 functional-spec 3.1·3.2, BR1~BR3). 결제 시도, 확정 결제, 환불 기록, 정산 사건이 DB에 함께 남는지 봅니다.
 *
 * <p>시각은 공용 고정 Clock 빈 대신 "한 번 얻은 시각 t"가 결제 행·시도·사건 시각·사건 본문에 똑같이 들어가는지, 그리고 UTC
 * 현재 시각에 가까운지로 확인합니다(고정 Clock 빈은 토큰 검증까지 바꿉니다). 이 비교는 시험 JVM 시간대와 관계없이 성립하고,
 * JVM이 KST이면 엔티티 시각을 두 번 바꾸는 오류(9시간 어긋남)를 잡습니다.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class PaymentFlowTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer issuer;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private com.onerty.yeogi.common.reservation.ReservationExpiry expiry;

    private PaymentTestSupport t;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() {
        t = new PaymentTestSupport(mvc, issuer, jdbc, objectMapper);
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(PaymentService.PAY_LOGGER)).addAppender(logs);
        ((Logger) LoggerFactory.getLogger(PaymentService.CANCEL_LOGGER)).addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(PaymentService.PAY_LOGGER)).detachAppender(logs);
        ((Logger) LoggerFactory.getLogger(PaymentService.CANCEL_LOGGER)).detachAppender(logs);
    }

    private JsonNode event(long reservationId, String type) throws Exception {
        return objectMapper.readTree(jdbc.queryForObject("SELECT payload FROM settlement_event WHERE event_type = ? "
                + "AND JSON_EXTRACT(payload, '$.reservationId') = ?", String.class, type, reservationId));
    }

    private LocalDateTime occurredAt(long reservationId, String type) {
        return jdbc.queryForObject("SELECT occurred_at FROM settlement_event WHERE event_type = ? "
                + "AND JSON_EXTRACT(payload, '$.reservationId') = ?", LocalDateTime.class, type, reservationId);
    }

    private static Instant utc(LocalDateTime value) {
        return value.toInstant(ZoneOffset.UTC);
    }

    private List<String> messages() {
        return logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    void paymentStoresOneInstantEverywhereAndRecordsCompletedEvent() throws Exception {
        long id = t.reservation();

        MvcResult result = t.pay(id, 100_000);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        var row = jdbc.queryForMap("SELECT id, paid_at, created_at, updated_at FROM payment WHERE reservation_id = ?", id);
        long paymentId = ((Number) row.get("id")).longValue();
        LocalDateTime paidAt = (LocalDateTime) row.get("paid_at");
        assertThat(row.get("created_at")).isEqualTo(paidAt);
        assertThat(row.get("updated_at")).isEqualTo(paidAt);
        assertThat(Duration.between(utc(paidAt), Instant.now()).abs()).isLessThan(Duration.ofMinutes(1)); // UTC로 저장(ADR-015)

        var attempt = jdbc.queryForMap("SELECT result, payment_id, requested_amount, expected_amount, requested_by, attempted_at "
                + "FROM payment_attempt WHERE reservation_id = ?", id);
        assertThat(attempt.get("result")).isEqualTo("SUCCEEDED");
        assertThat(((Number) attempt.get("payment_id")).longValue()).isEqualTo(paymentId);
        assertThat(attempt.get("requested_amount")).isEqualTo(100_000);
        assertThat(attempt.get("expected_amount")).isEqualTo(100_000);
        assertThat(((Number) attempt.get("requested_by")).longValue()).isEqualTo(t.fx.userId);
        assertThat(attempt.get("attempted_at")).isEqualTo(paidAt);

        JsonNode payload = event(id, "PAYMENT_COMPLETED");
        assertThat(payload.get("paymentId").asLong()).isEqualTo(paymentId);
        assertThat(payload.get("amount").asInt()).isEqualTo(100_000);
        assertThat(payload.get("accommodationId").asLong()).isEqualTo(t.fx.accommodationId);
        assertThat(payload.get("hostId").asLong()).isEqualTo(t.fx.hostId);
        assertThat(payload.get("checkOutDate").asText()).isEqualTo(jdbc.queryForObject(
                "SELECT DATE_FORMAT(check_out, '%Y-%m-%d') FROM reservation WHERE id = ?", String.class, id));
        assertThat(Instant.parse(payload.get("paidAt").asText())).isEqualTo(utc(paidAt));
        assertThat(occurredAt(id, "PAYMENT_COMPLETED")).isEqualTo(paidAt);
        assertThat(jdbc.queryForObject("SELECT aggregate_type FROM settlement_event WHERE event_type = 'PAYMENT_COMPLETED' "
                + "AND JSON_EXTRACT(payload, '$.reservationId') = ?", String.class, id)).isEqualTo("PAYMENT");
        assertThat(t.body(result).get("data").get("id").asLong()).isEqualTo(paymentId);
        assertThat(LocalDateTime.parse(t.body(result).get("data").get("paidAt").asText())).isEqualTo(paidAt); // 응답도 UTC
        assertThat(messages()).contains("payment.pay result=success reservationId=" + id + " paymentId=" + paymentId);
    }

    @Test
    void amountMismatchKeepsOnlyAttemptAndNoPaymentOrEvent() throws Exception {
        long id = t.reservation();
        long versionBefore = jdbc.queryForObject("SELECT version FROM reservation WHERE id = ?", Long.class, id);

        MvcResult result = t.pay(id, 99_999);

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(t.code(result)).isEqualTo("r0003");
        assertThat(jdbc.queryForObject("SELECT CONCAT(result, ':', requested_amount, ':', expected_amount, ':', "
                + "IFNULL(payment_id, '-')) FROM payment_attempt WHERE reservation_id = ?", String.class, id))
                .isEqualTo("AMOUNT_MISMATCH:99999:100000:-");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment WHERE reservation_id = ?", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT version FROM reservation WHERE id = ?", Long.class, id)).isEqualTo(versionBefore);
        assertThat(t.events(id)).isEqualTo(1); // 예약 생성 사건만
        assertThat(messages()).contains("payment.pay result=rejected reservationId=" + id + " reason=amount_mismatch")
                .noneMatch(m -> m.contains("99999") || m.contains("100000"));
    }

    @Test
    void rePaymentAfterMismatchLeavesTwoAttemptsAndOnePayment() throws Exception {
        long id = t.reservation();
        t.pay(id, 1);

        assertThat(t.pay(id, 100_000).getResponse().getStatus()).isEqualTo(200);

        assertThat(jdbc.queryForObject("SELECT GROUP_CONCAT(result ORDER BY id) FROM payment_attempt WHERE reservation_id = ?",
                String.class, id)).isEqualTo("AMOUNT_MISMATCH,SUCCEEDED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment WHERE reservation_id = ?", Integer.class, id)).isEqualTo(1);
        assertThat(t.state(id)).isEqualTo("RESERVED|COMPLETED|rooms=2|cancel=0");
    }

    @Test
    void cancelRecordsFullRefundAndRefundedEventWithRefundId() throws Exception {
        long id = t.reservation();
        t.pay(id, 100_000);
        int stockBefore = t.stockOf(id);

        MvcResult result = t.cancel(id, "{\"reservationId\":" + id + ",\"reason\":\"일정 변경\"}", t.token(t.fx.userId));

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        var refund = jdbc.queryForMap("SELECT c.id, c.refund_amount, c.cancel_type, c.reason, c.canceled_at, c.created_at, "
                + "p.id AS payment_id, p.updated_at, p.status FROM payment_cancel c JOIN payment p ON p.id = c.payment_id "
                + "WHERE p.reservation_id = ?", id);
        LocalDateTime canceledAt = (LocalDateTime) refund.get("canceled_at");
        assertThat(refund.get("refund_amount")).isEqualTo(100_000);
        assertThat(refund.get("cancel_type")).isEqualTo("CUSTOMER_CANCEL");
        assertThat(refund.get("reason")).isEqualTo("일정 변경");
        assertThat(refund.get("created_at")).isEqualTo(canceledAt);
        assertThat(refund.get("updated_at")).isEqualTo(canceledAt);
        assertThat(refund.get("status")).isEqualTo("CANCELED");
        assertThat(t.state(id)).isEqualTo("CANCELED|CANCELED|rooms=0|cancel=1");
        assertThat(t.stockOf(id)).isEqualTo(stockBefore + 2);
        assertThat(jdbc.queryForObject("SELECT cancel_type FROM reservation WHERE id = ?", String.class, id)).isEqualTo("CUSTOMER_CANCEL");

        JsonNode payload = event(id, "PAYMENT_REFUNDED");
        assertThat(payload.get("refundId").asLong()).isEqualTo(((Number) refund.get("id")).longValue());
        assertThat(payload.get("paymentId").asLong()).isEqualTo(((Number) refund.get("payment_id")).longValue());
        assertThat(payload.get("refundAmount").asInt()).isEqualTo(100_000);
        assertThat(payload.get("cancelType").asText()).isEqualTo("CUSTOMER_CANCEL");
        assertThat(Instant.parse(payload.get("canceledAt").asText())).isEqualTo(utc(canceledAt));
        assertThat(occurredAt(id, "PAYMENT_REFUNDED")).isEqualTo(canceledAt);
        assertThat(messages()).contains("payment.cancel result=success reservationId=" + id + " refundId=" + refund.get("id"));
    }

    @Test
    void payThenCancelLeavesFiveEventsInOrder() throws Exception {
        long id = t.reservation();
        t.pay(id, 100_000);
        t.cancel(id);

        assertThat(jdbc.queryForObject("SELECT GROUP_CONCAT(CONCAT(event_type, IFNULL(CONCAT(':', JSON_UNQUOTE(JSON_EXTRACT(payload, "
                + "'$.cause'))), '')) ORDER BY sequence) FROM settlement_event WHERE JSON_EXTRACT(payload, '$.reservationId') = ?",
                String.class, id)).isEqualTo("RESERVATION_STATUS_CHANGED:CREATED,RESERVATION_STATUS_CHANGED:PAID,PAYMENT_COMPLETED,"
                + "RESERVATION_STATUS_CHANGED:CUSTOMER_CANCEL,PAYMENT_REFUNDED");
    }

    @Test
    void secondCancelIsRejectedAndKeepsOneRefund() throws Exception {
        long id = t.reservation();
        t.pay(id, 100_000);
        t.cancel(id);

        MvcResult again = t.cancel(id);

        assertThat(again.getResponse().getStatus()).isEqualTo(400);
        assertThat(t.code(again)).isEqualTo("r0004");
        assertThat(t.state(id)).isEqualTo("CANCELED|CANCELED|rooms=0|cancel=1");
        assertThat(t.events(id)).isEqualTo(5);
    }

    @Test
    void reasonLongerThan255IsRejectedWithoutChanges() throws Exception {
        long id = t.reservation();
        t.pay(id, 100_000);

        MvcResult tooLong = t.cancel(id, "{\"reservationId\":" + id + ",\"reason\":\"" + "가".repeat(256) + "\"}", t.token(t.fx.userId));

        assertThat(tooLong.getResponse().getStatus()).isEqualTo(400);
        assertThat(t.code(tooLong)).isEqualTo("c0001");
        assertThat(t.state(id)).isEqualTo("RESERVED|COMPLETED|rooms=2|cancel=0");
        MvcResult max = t.cancel(id, "{\"reservationId\":" + id + ",\"reason\":\"" + "가".repeat(255) + "\"}", t.token(t.fx.userId));
        assertThat(max.getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void missingReservationIs404() throws Exception {
        assertThat(t.pay(Long.MAX_VALUE, 100_000).getResponse().getStatus()).isEqualTo(404);
        assertThat(t.cancel(Long.MAX_VALUE).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void linkedLegacyPendingPaymentBlocksPaymentWith409P0003() throws Exception {
        long id = t.reservation();
        jdbc.update("INSERT INTO payment (amount, paid_at, status, reservation_id) VALUES (100000, NULL, 'PENDING', ?)", id);

        MvcResult result = t.pay(id, 100_000);

        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(t.code(result)).isEqualTo("p0003");
        assertThat(t.state(id)).isEqualTo("PENDING|PENDING|rooms=2|cancel=0");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempt WHERE reservation_id = ?", Integer.class, id)).isZero();
        assertThat(messages()).contains("payment.pay result=rejected reservationId=" + id + " reason=legacy_pending");
    }

    @Test
    void detachedLegacyFailedPaymentAllowsRePaymentOnce() throws Exception {
        long id = t.reservation();
        // V7이 처리한 모양: FAILED 행은 예약 연결이 끊기고, 시도(LEGACY_FAILED)만 예약을 가리킵니다.
        jdbc.update("INSERT INTO payment (amount, paid_at, status, reservation_id) VALUES (1, '2026-01-01 00:00:00', 'FAILED', NULL)");
        long legacy = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO payment_attempt (attempted_at, legacy_status, requested_amount, result, payment_id, reservation_id) "
                + "VALUES ('2026-01-01 00:00:00', 'FAILED', 1, 'LEGACY_FAILED', ?, ?)", legacy, id);

        assertThat(t.pay(id, 100_000).getResponse().getStatus()).isEqualTo(200);
        MvcResult again = t.pay(id, 100_000);

        assertThat(again.getResponse().getStatus()).isEqualTo(409);
        assertThat(t.code(again)).isEqualTo("r0002");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment WHERE reservation_id = ? AND status = 'COMPLETED'",
                Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT GROUP_CONCAT(result ORDER BY id) FROM payment_attempt WHERE reservation_id = ?",
                String.class, id)).isEqualTo("LEGACY_FAILED,SUCCEEDED");
    }

    @Test
    void reservationWithoutAttributionSnapshotIs409R0006() throws Exception {
        long id = t.reservation();
        jdbc.update("UPDATE reservation SET accommodation_id = NULL, host_id = NULL WHERE id = ?", id);

        MvcResult result = t.pay(id, 100_000);

        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(t.code(result)).isEqualTo("r0006");
        assertThat(t.state(id)).isEqualTo("PENDING|-|rooms=2|cancel=0");
        assertThat(t.events(id)).isEqualTo(1);
    }

    @Test
    void uncontendedPaymentAndCancelRespondWithinTarget() throws Exception {
        // NFR8.12: 경합 없는 결제·취소(2박)는 각각 목표 1초, 실패 조건 10초. 측정값을 출력합니다.
        long id = t.reservation();
        t.pay(t.reservation(), 100_000); // 첫 호출의 클래스 로딩·연결 준비를 측정에서 뺍니다.

        long started = System.nanoTime();
        assertThat(t.pay(id, 100_000).getResponse().getStatus()).isEqualTo(200);
        long payMillis = (System.nanoTime() - started) / 1_000_000;
        started = System.nanoTime();
        assertThat(t.cancel(id).getResponse().getStatus()).isEqualTo(200);
        long cancelMillis = (System.nanoTime() - started) / 1_000_000;

        System.out.println("[payment] uncontended pay=" + payMillis + "ms cancel=" + cancelMillis + "ms (target 1000ms)");
        assertThat(payMillis).isLessThan(10_000L);
        assertThat(cancelMillis).isLessThan(10_000L);
    }

    @Test
    void paymentAfterUnpaidExpiryIs409R0002AndLegacyPendingPaymentIsKept() throws Exception {
        // U6 사람 결정 Q1 A: 이전 PENDING 결제가 연결된 예약도 만료되고, 결제 행은 그대로이며 그 뒤 결제는 409 r0002입니다.
        long id = t.reservation();
        jdbc.update("INSERT INTO payment (amount, paid_at, status, reservation_id) VALUES (100000, NULL, 'PENDING', ?)", id);
        jdbc.update("UPDATE reservation SET created_at = created_at - INTERVAL 20 MINUTE WHERE id = ?", id);

        assertThat(expiry.expireOne(id, LocalDateTime.now().minusMinutes(15)).result())
                .isEqualTo(com.onerty.yeogi.common.reservation.ExpiryOutcome.Result.EXPIRED);
        MvcResult result = t.pay(id, 100_000);

        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(t.code(result)).isEqualTo("r0002");
        assertThat(t.state(id)).isEqualTo("CANCELED|PENDING|rooms=0|cancel=0");
        assertThat(jdbc.queryForObject("SELECT cancel_type FROM reservation WHERE id = ?", String.class, id)).isEqualTo("UNPAID_EXPIRED");
    }
}
