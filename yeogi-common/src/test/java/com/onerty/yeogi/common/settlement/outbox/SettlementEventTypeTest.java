package com.onerty.yeogi.common.settlement.outbox;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** 사건 유형 저장 문자열(BR1.2)과 사건 ID(BR2.1, NFR7.7). DB 없이 실행합니다. */
class SettlementEventTypeTest {

    @Test
    void storedValuesMatchContract() {
        assertThat(Arrays.stream(SettlementEventType.values()).map(SettlementEventType::storedValue))
                .containsExactly("PAYMENT_COMPLETED", "PAYMENT_REFUNDED", "RESERVATION_EXPIRED",
                        "RESERVATION_STATUS_CHANGED", "SETTLEMENT_BACKFILLED");
        assertThat(SettlementEventType.SETTLEMENT_BACKFILLED.storedValue()).isEqualTo("SETTLEMENT_BACKFILLED");
    }

    @Test
    void storedValuesFitColumnAndUseUpperSnakeCase() {
        for (SettlementEventType type : SettlementEventType.values()) {
            assertThat(type.storedValue()).matches("[A-Z][A-Z0-9_]*").hasSizeLessThanOrEqualTo(50);
        }
        assertThat(AggregateType.values()).extracting(Enum::name).containsExactly("RESERVATION", "PAYMENT");
    }

    @Test
    void eventIdsAreRandomVersion4LowercaseUuids() {
        JdbcSettlementEventStore store = new JdbcSettlementEventStore(mock(NamedParameterJdbcTemplate.class));
        Set<UUID> ids = new HashSet<>();
        for (int i = 0; i < 50; i++) {
            UUID id = store.record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, 1,
                    Instant.parse("2026-11-30T15:00:00Z"), Map.of("paymentId", 1));
            assertThat(id.version()).isEqualTo(4);
            assertThat(id.toString()).hasSize(36).isLowerCase();
            ids.add(id);
        }
        assertThat(ids).hasSize(50);
    }
}
