package com.onerty.yeogi.common.settlement.outbox;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * {@link SettlementEventRecorder}·{@link SettlementEventReader}의 JDBC 구현(U2 logical-components.md).
 *
 * <p>추가만 하는 표라 INSERT와 SELECT만 둡니다(NFR7.3). 순번은 DB 자동 증가로만 정하고, 기록 전에 순번을 읽거나
 * 표를 잠그지 않습니다(NFR7.2). 시각은 마이크로초로 버림한 뒤 UTC 값으로 바인딩합니다(NFR7.8).
 * 예외는 잡지 않고 호출한 쪽으로 전파합니다(NFR7.9).
 */
@Component
public class JdbcSettlementEventStore implements SettlementEventRecorder, SettlementEventReader {

    static final int SCHEMA_VERSION = 1;

    private static final String INSERT = """
            INSERT INTO settlement_event
              (event_id, event_type, schema_version, aggregate_type, aggregate_id, occurred_at, payload)
            VALUES (:eventId, :eventType, :schemaVersion, :aggregateType, :aggregateId, :occurredAt, :payload)
            """;
    private static final String COLUMNS = """
            SELECT sequence, event_id, event_type, schema_version, aggregate_type, aggregate_id, occurred_at, payload
              FROM settlement_event
            """;
    private static final String SELECT_AFTER = COLUMNS + " WHERE sequence > :after ORDER BY sequence LIMIT :limit";
    private static final String SELECT_BY_AGGREGATE = COLUMNS
            + " WHERE aggregate_type = :aggregateType AND aggregate_id = :aggregateId ORDER BY sequence";

    private static final RowMapper<SettlementEvent> ROW_MAPPER = (rs, rowNum) -> new SettlementEvent(
            rs.getLong("sequence"),
            UUID.fromString(rs.getString("event_id")),
            SettlementEventType.valueOf(rs.getString("event_type")),
            rs.getInt("schema_version"),
            AggregateType.valueOf(rs.getString("aggregate_type")),
            rs.getLong("aggregate_id"),
            rs.getObject("occurred_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
            rs.getString("payload"));

    private final NamedParameterJdbcTemplate jdbc;
    private final SettlementEventPayloadWriter payloadWriter = new SettlementEventPayloadWriter();

    public JdbcSettlementEventStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID record(SettlementEventType eventType, AggregateType aggregateType, long aggregateId,
                       Instant occurredAt, Object payload) {
        if (eventType == null) {
            throw new InvalidSettlementEventException("eventType must not be null");
        }
        requireAggregate(aggregateType, aggregateId);
        if (occurredAt == null) {
            throw new InvalidSettlementEventException("occurredAt must not be null");
        }
        String payloadJson = payloadWriter.write(payload);
        UUID eventId = UUID.randomUUID();
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("eventId", eventId.toString())
                .addValue("eventType", eventType.storedValue())
                .addValue("schemaVersion", SCHEMA_VERSION)
                .addValue("aggregateType", aggregateType.name())
                .addValue("aggregateId", aggregateId)
                .addValue("occurredAt", toUtc(occurredAt))
                .addValue("payload", payloadJson);
        jdbc.update(INSERT, params);
        return eventId;
    }

    @Override
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public List<SettlementEvent> findAfter(long after, int limit) {
        if (after < 0) {
            throw new InvalidSettlementEventException("after must not be negative");
        }
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new InvalidSettlementEventException("limit must be between 1 and " + MAX_LIMIT);
        }
        return jdbc.query(SELECT_AFTER, new MapSqlParameterSource().addValue("after", after).addValue("limit", limit),
                ROW_MAPPER);
    }

    @Override
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public List<SettlementEvent> findByAggregate(AggregateType aggregateType, long aggregateId) {
        requireAggregate(aggregateType, aggregateId);
        return jdbc.query(SELECT_BY_AGGREGATE, new MapSqlParameterSource()
                .addValue("aggregateType", aggregateType.name())
                .addValue("aggregateId", aggregateId), ROW_MAPPER);
    }

    /** UTC 순간값을 마이크로초로 버림해 UTC 기준 날짜·시각으로 바꿉니다. JVM 기본 시간대를 쓰지 않습니다. */
    static LocalDateTime toUtc(Instant instant) {
        return LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
    }

    private static void requireAggregate(AggregateType aggregateType, long aggregateId) {
        if (aggregateType == null) {
            throw new InvalidSettlementEventException("aggregateType must not be null");
        }
        if (aggregateId < 1) {
            throw new InvalidSettlementEventException("aggregateId must be positive");
        }
    }
}
