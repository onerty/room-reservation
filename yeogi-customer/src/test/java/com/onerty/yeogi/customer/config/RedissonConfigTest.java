package com.onerty.yeogi.customer.config;

import org.junit.jupiter.api.Test;
import org.redisson.config.Config;
import org.redisson.config.SingleServerConfig;
import org.springframework.boot.autoconfigure.data.redis.RedisProperties;

import static org.assertj.core.api.Assertions.assertThat;

class RedissonConfigTest {

    @Test
    void usesConfiguredHostPortAndDatabase() {
        RedisProperties props = new RedisProperties();
        props.setHost("redis.internal");
        props.setPort(65409);
        props.setDatabase(7);

        SingleServerConfig server = RedissonConfig.createConfig(props).useSingleServer();

        assertThat(server.getAddress()).isEqualTo("redis://redis.internal:65409");
        assertThat(server.getDatabase()).isEqualTo(7);
        assertThat(server.getPassword()).isNull();
        assertThat(server.getUsername()).isNull();
    }

    @Test
    void defaultsToLocalhostWhenNothingConfigured() {
        SingleServerConfig server = RedissonConfig.createConfig(new RedisProperties()).useSingleServer();

        assertThat(server.getAddress()).isEqualTo("redis://localhost:6379");
        assertThat(server.getDatabase()).isZero();
    }

    @Test
    void passesCredentialsAndTlsScheme() {
        RedisProperties props = new RedisProperties();
        props.setUsername("app");
        props.setPassword("secret");
        props.getSsl().setEnabled(true);

        Config config = RedissonConfig.createConfig(props);
        SingleServerConfig server = config.useSingleServer();

        assertThat(server.getAddress()).startsWith("rediss://");
        assertThat(server.getUsername()).isEqualTo("app");
        assertThat(server.getPassword()).isEqualTo("secret");
    }

    @Test
    void ignoresBlankPassword() {
        RedisProperties props = new RedisProperties();
        props.setPassword("");

        assertThat(RedissonConfig.createConfig(props).useSingleServer().getPassword()).isNull();
    }
}
