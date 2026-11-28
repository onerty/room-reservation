package com.onerty.yeogi.common.settlement.outbox;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 인자 검증(BR1.2~BR1.4, BR4.2, NFR7.5, NFR7.6). 저장소를 직접 만들어 DB 없이 실행합니다.
 * 트랜잭션 확인(MANDATORY)은 Spring 프록시가 하므로 여기서는 다루지 않습니다(통합 테스트에서 확인).
 */
class SettlementEventValidationTest {

    private static final Instant AT = Instant.parse("2026-11-30T15:00:00Z");
    private static final Map<String, Object> BODY = Map.of("reservationId", 1, "amount", 98_765);

    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final JdbcSettlementEventStore store = new JdbcSettlementEventStore(jdbc);

    @Test
    void rejectsMissingEventType() {
        assertRejected(() -> store.record(null, AggregateType.PAYMENT, 1, AT, BODY), "eventType must not be null");
    }

    @Test
    void rejectsMissingAggregateType() {
        assertRejected(() -> store.record(SettlementEventType.PAYMENT_COMPLETED, null, 1, AT, BODY),
                "aggregateType must not be null");
    }

    @Test
    void rejectsNonPositiveAggregateId() {
        assertRejected(() -> store.record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, 0, AT, BODY),
                "aggregateId must be positive");
        assertRejected(() -> store.record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, -5, AT, BODY),
                "aggregateId must be positive");
    }

    @Test
    void rejectsMissingOccurredAt() {
        assertRejected(() -> store.record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, 1, null, BODY),
                "occurredAt must not be null");
    }

    @Test
    void rejectsMissingPayloadWithoutTouchingDatabase() {
        assertRejected(() -> store.record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, 1, AT, null),
                "payload must not be null");
    }

    @Test
    void rejectionMessageHasNoPayloadValues() {
        Map<String, Object> envelopeLeak = Map.of("eventId", "x", "amount", 98_765);
        assertThatThrownBy(() -> store.record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, 1, AT,
                envelopeLeak))
                .isInstanceOf(InvalidSettlementEventException.class)
                .hasMessageNotContaining("98765");
        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsInvalidFindAfterArguments() {
        assertRejected(() -> store.findAfter(-1, 10), "after must not be negative");
        assertRejected(() -> store.findAfter(0, 0), "limit must be between 1 and 500");
        assertRejected(() -> store.findAfter(0, 501), "limit must be between 1 and 500");
    }

    @Test
    void rejectsInvalidFindByAggregateArguments() {
        assertRejected(() -> store.findByAggregate(null, 1), "aggregateType must not be null");
        assertRejected(() -> store.findByAggregate(AggregateType.RESERVATION, 0), "aggregateId must be positive");
    }

    private void assertRejected(Runnable call, String message) {
        assertThatThrownBy(call::run).isInstanceOf(InvalidSettlementEventException.class).hasMessage(message);
        verifyNoInteractions(jdbc);
    }
}
