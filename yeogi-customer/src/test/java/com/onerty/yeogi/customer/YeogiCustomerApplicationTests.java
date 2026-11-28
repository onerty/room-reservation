package com.onerty.yeogi.customer;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class YeogiCustomerApplicationTests {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void startsWithUtcDatabaseSession() {
        assertThat(jdbc.queryForObject("SELECT @@session.time_zone", String.class)).isIn("UTC", "+00:00");
    }

}
