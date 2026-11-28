package com.onerty.yeogi.common.settlement.outbox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.onerty.yeogi.common.settlement.outbox.OutboxTestSupport.uniqueAggregateId;
import static org.assertj.core.api.Assertions.assertThat;

/** 기록·조회(FR4.1, BR2.1~BR2.4, BR4.2, BR4.3). 실제 MySQL 검증 스키마(V3 적용)가 필요합니다. */
@SpringBootTest
class SettlementEventStoreIntegrationTest {

    private static final Instant AT = Instant.parse("2026-11-30T15:00:00Z");

    @Autowired
    private SettlementEventRecorder recorder;

    @Autowired
    private SettlementEventReader reader;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID record(SettlementEventType type, AggregateType aggregateType, long id, Object payload) {
        return tx.execute(status -> recorder.record(type, aggregateType, id, AT, payload));
    }

    @Test
    void committedEventIsStoredWithAllColumns() {
        long paymentId = uniqueAggregateId();
        UUID eventId = record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, paymentId,
                Map.of("paymentId", paymentId, "amount", 150_000, "paidAt", AT));

        Map<String, Object> row = jdbc.queryForMap("SELECT event_id, event_type, schema_version, aggregate_type, "
                + "aggregate_id, DATE_FORMAT(occurred_at, '%Y-%m-%d %H:%i:%s.%f') AS occurred, "
                + "JSON_EXTRACT(payload, '$.amount') AS amount, JSON_UNQUOTE(JSON_EXTRACT(payload, '$.paidAt')) AS paid_at "
                + "FROM settlement_event WHERE event_id = ?", eventId.toString());
        assertThat(row.get("event_type")).isEqualTo("PAYMENT_COMPLETED");
        assertThat(((Number) row.get("schema_version")).intValue()).isEqualTo(1);
        assertThat(row.get("aggregate_type")).isEqualTo("PAYMENT");
        assertThat(((Number) row.get("aggregate_id")).longValue()).isEqualTo(paymentId);
        assertThat(row.get("occurred")).isEqualTo("2026-11-30 15:00:00.000000");
        assertThat(row.get("amount").toString()).isEqualTo("150000");
        assertThat(row.get("paid_at")).isEqualTo("2026-11-30T15:00:00Z");
    }

    @Test
    void findByAggregateReturnsOnlyThatAggregateInSequenceOrder() throws Exception {
        long reservationId = uniqueAggregateId();
        UUID first = record(SettlementEventType.RESERVATION_STATUS_CHANGED, AggregateType.RESERVATION, reservationId,
                Map.of("reservationId", reservationId, "newStatus", "PENDING", "cause", "CREATED"));
        UUID second = record(SettlementEventType.RESERVATION_EXPIRED, AggregateType.RESERVATION, reservationId,
                Map.of("reservationId", reservationId, "cancelType", "UNPAID_EXPIRED"));
        record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, reservationId, Map.of("paymentId", 1));

        List<SettlementEvent> events = reader.findByAggregate(AggregateType.RESERVATION, reservationId);
        assertThat(events).extracting(SettlementEvent::eventId).containsExactly(first, second);
        assertThat(events.get(0).sequence()).isLessThan(events.get(1).sequence());
        assertThat(events).allSatisfy(event -> {
            assertThat(event.aggregateType()).isEqualTo(AggregateType.RESERVATION);
            assertThat(event.schemaVersion()).isEqualTo(1);
            assertThat(event.occurredAt()).isEqualTo(AT);
        });
        // MySQL JSON 타입은 저장할 때 공백 등 표기를 정규화하므로, 문자열이 아니라 값으로 비교합니다.
        JsonNode body = new ObjectMapper().readTree(events.get(1).payloadJson());
        assertThat(body.get("cancelType").asText()).isEqualTo("UNPAID_EXPIRED");
        assertThat(body.get("reservationId").asLong()).isEqualTo(reservationId);
    }

    @Test
    void findByAggregateReturnsEmptyListForUnknownAggregate() {
        assertThat(reader.findByAggregate(AggregateType.PAYMENT, uniqueAggregateId())).isEmpty();
    }

    @Test
    void findAfterReturnsLaterEventsInOrderUpToLimit() {
        long id = uniqueAggregateId();
        UUID a = record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, id, Map.of("n", 1));
        UUID b = record(SettlementEventType.PAYMENT_REFUNDED, AggregateType.PAYMENT, id, Map.of("n", 2));
        UUID c = record(SettlementEventType.PAYMENT_REFUNDED, AggregateType.PAYMENT, id, Map.of("n", 3));
        List<SettlementEvent> mine = reader.findByAggregate(AggregateType.PAYMENT, id);
        long beforeA = mine.get(0).sequence() - 1;

        List<SettlementEvent> page = reader.findAfter(beforeA, 2);
        assertThat(page).hasSize(2);
        assertThat(page.get(0).sequence()).isGreaterThan(beforeA);
        assertThat(page.get(0).sequence()).isLessThan(page.get(1).sequence());
        assertThat(page.get(0).eventId()).isEqualTo(a);

        List<SettlementEvent> afterA = reader.findAfter(mine.get(0).sequence(), SettlementEventReader.MAX_LIMIT);
        assertThat(afterA).extracting(SettlementEvent::sequence).allMatch(sequence -> sequence > mine.get(0).sequence());
        assertThat(afterA).extracting(SettlementEvent::eventId).contains(b, c).doesNotContain(a);
    }

    @Test
    void findAfterLastSequenceReturnsNothingNew() {
        long id = uniqueAggregateId();
        record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, id, Map.of("n", 1));
        Long max = jdbc.queryForObject("SELECT MAX(sequence) FROM settlement_event", Long.class);
        assertThat(reader.findAfter(max, 10)).isEmpty();
    }

    @Test
    void sameContentTwiceCreatesTwoDistinctEvents() {
        long id = uniqueAggregateId();
        Map<String, Object> body = Map.of("paymentId", id, "amount", 1);
        UUID first = record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, id, body);
        UUID second = record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, id, body);
        assertThat(first).isNotEqualTo(second);
        assertThat(reader.findByAggregate(AggregateType.PAYMENT, id)).hasSize(2);
    }
}
