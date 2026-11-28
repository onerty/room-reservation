package com.onerty.yeogi.common.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/** 결제 사건 본문이 계약 C2와 같은 키만 갖고 개인정보가 없는지 확인합니다(U5 BR3.2, BR3.3, NFR7.49). */
class PaymentEventPayloadTest {

    /** 정산 사건 기록기(SettlementEventPayloadWriter)와 같은 설정입니다. */
    private final ObjectMapper mapper = JsonMapper.builder().addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();

    private static final Set<String> FORBIDDEN = Set.of("userId", "user", "nickname", "phoneNumber", "email", "card",
            "cardNumber", "requestedBy", "reason");

    private Set<String> keys(JsonNode node) {
        Set<String> keys = new TreeSet<>();
        node.fieldNames().forEachRemaining(keys::add);
        return keys;
    }

    @Test
    void paymentCompletedHasExactlyContractFields() {
        JsonNode node = mapper.valueToTree(new PaymentCompletedPayload(1, 2, 3, LocalDate.of(2031, 1, 2), 4, 100_000,
                Instant.parse("2031-01-01T00:00:00.123456Z")));

        assertThat(keys(node)).containsExactly("accommodationId", "amount", "checkOutDate", "hostId", "paidAt", "paymentId",
                "reservationId");
        assertThat(node.get("checkOutDate").asText()).isEqualTo("2031-01-02");
        assertThat(node.get("paidAt").asText()).isEqualTo("2031-01-01T00:00:00.123456Z");
        assertThat(node.get("amount").isInt()).isTrue();
    }

    @Test
    void paymentRefundedHasExactlyContractFields() {
        JsonNode node = mapper.valueToTree(new PaymentRefundedPayload(1, 4, 9, 100_000,
                Instant.parse("2031-01-01T01:00:00Z"), "CUSTOMER_CANCEL"));

        assertThat(keys(node)).containsExactly("cancelType", "canceledAt", "paymentId", "refundAmount", "refundId",
                "reservationId");
        assertThat(node.get("canceledAt").asText()).isEqualTo("2031-01-01T01:00:00Z");
        assertThat(node.get("cancelType").asText()).isEqualTo("CUSTOMER_CANCEL");
    }

    @Test
    void payloadsCarryNoPersonalOrEnvelopeFields() {
        Set<String> all = new TreeSet<>(keys(mapper.valueToTree(new PaymentCompletedPayload(1, 2, 3, LocalDate.of(2031, 1, 2),
                4, 1, Instant.EPOCH))));
        all.addAll(keys(mapper.valueToTree(new PaymentRefundedPayload(1, 4, 9, 1, Instant.EPOCH, "CUSTOMER_CANCEL"))));

        assertThat(all).doesNotContainAnyElementsOf(FORBIDDEN)
                .doesNotContainAnyElementsOf(Set.of("eventId", "eventType", "schemaVersion", "occurredAt"));
    }
}
