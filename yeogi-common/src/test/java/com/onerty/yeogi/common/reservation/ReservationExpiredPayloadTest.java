package com.onerty.yeogi.common.reservation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/** 만료 사건 본문이 계약 C2 두 필드만 갖는지 확인합니다(U6 NFR7.62). */
class ReservationExpiredPayloadTest {

    private final ObjectMapper mapper = JsonMapper.builder().addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();

    @Test
    void hasExactlyContractFields() {
        JsonNode node = mapper.valueToTree(new ReservationExpiredPayload(7, "UNPAID_EXPIRED"));

        Set<String> keys = new TreeSet<>();
        node.fieldNames().forEachRemaining(keys::add);
        assertThat(keys).containsExactly("cancelType", "reservationId");
        assertThat(node.get("reservationId").asLong()).isEqualTo(7);
        assertThat(node.get("cancelType").asText()).isEqualTo("UNPAID_EXPIRED");
    }

    @Test
    void carriesNoEnvelopeOrPersonalFields() {
        JsonNode node = mapper.valueToTree(new ReservationExpiredPayload(1, "UNPAID_EXPIRED"));

        for (String forbidden : Set.of("eventId", "eventType", "schemaVersion", "occurredAt", "userId", "amount", "nickname")) {
            assertThat(node.has(forbidden)).as(forbidden).isFalse();
        }
    }
}
