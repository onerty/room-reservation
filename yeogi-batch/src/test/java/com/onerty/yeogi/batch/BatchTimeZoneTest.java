package com.onerty.yeogi.batch;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Calendar;
import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class BatchTimeZoneTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void p6spyUsesUtcSession() {
        assertThat(jdbc.queryForObject("SELECT @@session.time_zone", String.class)).isIn("UTC", "+00:00");
    }

    @Test
    void storesUtcValueViaP6spy() {
        jdbc.execute("CREATE TEMPORARY TABLE utc_storage_fixture (stored_at DATETIME(6))");
        try {
            jdbc.update("INSERT INTO utc_storage_fixture VALUES (?)", statement -> statement.setTimestamp(
                    1, Timestamp.from(Instant.parse("2026-01-01T00:30:00.123456Z")),
                    Calendar.getInstance(TimeZone.getTimeZone("UTC"))));
            assertThat(jdbc.queryForObject("SELECT DATE_FORMAT(stored_at, '%Y-%m-%d %H:%i:%s.%f') FROM utc_storage_fixture",
                    String.class)).isEqualTo("2026-01-01 00:30:00.123456");
        } finally {
            jdbc.execute("DROP TEMPORARY TABLE utc_storage_fixture");
        }
    }
}
