package com.onerty.yeogi.common;

import com.onerty.yeogi.common.room.Payment;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class UtcStorageTest {

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    @ParameterizedTest
    @CsvSource({
            "2026-01-01T00:30:00Z, 2026-01-01 00:30:00.000000",
            "2025-12-31T14:59:59Z, 2025-12-31 14:59:59.000000",
            "2025-12-31T15:00:00Z, 2025-12-31 15:00:00.000000",
            "2026-01-01T00:30:00.123456Z, 2026-01-01 00:30:00.123456"
    })
    void storesUtcAndRestoresJvmLocalTime(String timestamp, String expectedDatabaseValue) {
        LocalDateTime input = LocalDateTime.ofInstant(Instant.parse(timestamp), ZoneId.systemDefault());
        Payment payment = Payment.builder().amount(100).paidAt(input).build();
        entityManager.persist(payment);
        entityManager.flush();
        entityManager.clear();

        String stored = jdbc.queryForObject("SELECT DATE_FORMAT(paid_at, '%Y-%m-%d %H:%i:%s.%f') FROM payment WHERE id=?",
                String.class, payment.getId());
        assertThat(stored).isEqualTo(expectedDatabaseValue);
        assertThat(entityManager.find(Payment.class, payment.getId()).getPaidAt()).isEqualTo(input);
    }
}
