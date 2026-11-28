package com.onerty.yeogi.common.settlement.outbox;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static com.onerty.yeogi.common.settlement.outbox.OutboxTestSupport.uniqueAggregateId;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 저장 시각이 실행 환경 시간대와 관계없이 같은 UTC 값인지 확인합니다(NFR7.8, BR2.3, ADR-015, 이슈 #3).
 * {@code test}(UTC JVM)와 {@code testKst}(Asia/Seoul JVM) 두 작업에서 모두 실행됩니다.
 */
@SpringBootTest
class SettlementEventTimeZoneTest {

    @Autowired
    private SettlementEventRecorder recorder;

    @Autowired
    private SettlementEventReader reader;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private JdbcTemplate jdbc;

    @ParameterizedTest
    @CsvSource({
            // KST 자정 직전·자정(UTC 15:00), 월말·연말 경계, 나노초는 마이크로초로 버림
            "2025-12-31T14:59:59.999999Z, 2025-12-31 14:59:59.999999, 2025-12-31T14:59:59.999999Z",
            "2025-12-31T15:00:00Z, 2025-12-31 15:00:00.000000, 2025-12-31T15:00:00Z",
            "2026-02-28T15:00:00Z, 2026-02-28 15:00:00.000000, 2026-02-28T15:00:00Z",
            "2026-01-01T00:30:00.123456789Z, 2026-01-01 00:30:00.123456, 2026-01-01T00:30:00.123456Z"
    })
    void storesSameUtcValueRegardlessOfJvmTimeZone(String occurredAt, String storedValue, String readBack) {
        long id = uniqueAggregateId();
        UUID eventId = tx.execute(status -> recorder.record(SettlementEventType.RESERVATION_STATUS_CHANGED,
                AggregateType.RESERVATION, id, Instant.parse(occurredAt), Map.of("reservationId", id)));

        String stored = jdbc.queryForObject("SELECT DATE_FORMAT(occurred_at, '%Y-%m-%d %H:%i:%s.%f') "
                + "FROM settlement_event WHERE event_id = ?", String.class, eventId.toString());
        assertThat(stored).isEqualTo(storedValue);
        assertThat(reader.findByAggregate(AggregateType.RESERVATION, id).get(0).occurredAt())
                .isEqualTo(Instant.parse(readBack));
    }
}
