package com.onerty.yeogi.common.settlement.outbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 본문 직렬화(BR1.4, BR3.1, BR3.2, NFR7.6). DB 없이 실행합니다. */
class SettlementEventPayloadWriterTest {

    private final SettlementEventPayloadWriter writer = new SettlementEventPayloadWriter();

    record PaymentCompletedBody(long reservationId, long paymentId, int amount, Instant paidAt, LocalDate checkOutDate) {
    }

    @Test
    void writesRecordWithIsoUtcInstantAndPlainDate() {
        String json = writer.write(new PaymentCompletedBody(
                10L, 20L, 150_000, Instant.parse("2026-11-30T15:00:00.123456Z"), LocalDate.of(2026, 12, 2)));
        assertThat(json).isEqualTo("{\"reservationId\":10,\"paymentId\":20,\"amount\":150000,"
                + "\"paidAt\":\"2026-11-30T15:00:00.123456Z\",\"checkOutDate\":\"2026-12-02\"}");
    }

    @Test
    void writesMapInInsertionOrder() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("reservationId", 7);
        body.put("previousStatus", null);
        body.put("newStatus", "PENDING");
        assertThat(writer.write(body)).isEqualTo("{\"reservationId\":7,\"previousStatus\":null,\"newStatus\":\"PENDING\"}");
    }

    @Test
    void rejectsNull() {
        assertThatThrownBy(() -> writer.write(null))
                .isInstanceOf(InvalidSettlementEventException.class).hasMessage("payload must not be null");
    }

    @Test
    void rejectsNonObjectJson() {
        for (Object payload : List.of(List.of(1, 2), "text", 42, true)) {
            assertThatThrownBy(() -> writer.write(payload))
                    .isInstanceOf(InvalidSettlementEventException.class)
                    .hasMessage("payload must serialize to a JSON object");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"eventId", "eventType", "schemaVersion", "occurredAt"})
    void rejectsEnvelopeFields(String field) {
        assertThatThrownBy(() -> writer.write(Map.of(field, "x", "reservationId", 1)))
                .isInstanceOf(InvalidSettlementEventException.class)
                .hasMessage("payload must not contain envelope field " + field);
    }

    @Test
    void acceptsPayloadAtExactLimitAndRejectsOneByteMore() {
        String overhead = "{\"v\":\"\"}";
        String atLimit = "a".repeat(SettlementEventPayloadWriter.MAX_PAYLOAD_BYTES - overhead.length());
        assertThat(writer.write(Map.of("v", atLimit))).hasSize(SettlementEventPayloadWriter.MAX_PAYLOAD_BYTES);
        assertThatThrownBy(() -> writer.write(Map.of("v", atLimit + "a")))
                .isInstanceOf(InvalidSettlementEventException.class).hasMessage("payload exceeds 65536 bytes");
    }

    @Test
    void sizeLimitCountsUtf8Bytes() {
        // 한글 한 글자는 UTF-8로 3바이트입니다. 글자 수로는 상한 안이지만 바이트 수로는 넘습니다.
        String korean = "정".repeat(SettlementEventPayloadWriter.MAX_PAYLOAD_BYTES / 3);
        assertThatThrownBy(() -> writer.write(Map.of("v", korean)))
                .isInstanceOf(InvalidSettlementEventException.class);
    }

    static class Unserializable {
        private final String secret = "card-4111-1111";
    }

    @Test
    void unserializableObjectFailsWithoutLeakingValues() {
        assertThatThrownBy(() -> writer.write(new Unserializable()))
                .isInstanceOf(InvalidSettlementEventException.class)
                .hasNoCause()
                .hasMessageNotContaining("card-4111")
                .hasMessageContaining("Unserializable");
    }
}
