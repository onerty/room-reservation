package com.onerty.yeogi.customer.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.redisson.config.SingleServerConfig;
import org.springframework.boot.autoconfigure.data.redis.RedisProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * Redisson 클라이언트를 spring.data.redis.* 설정(환경 변수 REDIS_HOST, REDIS_PORT, SPRING_DATA_REDIS_DATABASE 등)으로 만듭니다.
 * Redisson 스타터가 이 클라이언트로 Spring Data Redis 연결도 만들므로, 토큰 블랙리스트·인증번호·예약 잠금이 모두 같은 Redis를 씁니다.
 */
@Configuration
public class RedissonConfig {

    @Bean
    public RedissonClient redissonClient(RedisProperties redisProperties) {
        return Redisson.create(createConfig(redisProperties));
    }

    static Config createConfig(RedisProperties redis) {
        Config config = new Config();
        String scheme = redis.getSsl().isEnabled() ? "rediss://" : "redis://";
        SingleServerConfig server = config.useSingleServer()
                .setAddress(scheme + redis.getHost() + ":" + redis.getPort())
                .setDatabase(redis.getDatabase());
        if (StringUtils.hasText(redis.getUsername())) {
            server.setUsername(redis.getUsername());
        }
        if (StringUtils.hasText(redis.getPassword())) {
            server.setPassword(redis.getPassword());
        }
        return config;
    }
}
