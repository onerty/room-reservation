package com.onerty.yeogi.common;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class YeogiCommonApplicationTests {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Test
    void startsWithUtcDatabaseSession() {
        assertThat(jdbc.queryForObject("SELECT @@session.time_zone", String.class)).isIn("UTC", "+00:00");
    }

    @Test
    void validateRejectsEmptySchema() throws SQLException {
        String name = "yeogi_verify_empty_" + UUID.randomUUID().toString().replace("-", "");
        String url;
        try (var connection = dataSource.getConnection()) {
            url = connection.getMetaData().getURL().replaceFirst("(?<=/)[^/?]+(?=\\?|$)", name);
        }
        jdbc.execute("CREATE DATABASE " + name);
        try {
            assertThatThrownBy(() -> {
                try (var context = new SpringApplicationBuilder(YeogiCommonApplication.class)
                        .web(WebApplicationType.NONE)
                        .run("--spring.datasource.url=" + url, "--spring.jpa.hibernate.ddl-auto=validate")) {
                    assertThat(context.isActive()).isFalse();
                }
            }).hasStackTraceContaining("Schema-validation: missing table");
        } finally {
            jdbc.execute("DROP DATABASE " + name);
        }
    }

}
