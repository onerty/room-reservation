package com.onerty.yeogi.batch.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * 현재 시각을 주입받기 위한 Clock(ADR-015). 시간대는 UTC이고, 업무 날짜는 사용하는 쪽에서 KST로 바꿔 계산합니다.
 * 다른 모듈이 공통 Clock 빈을 제공하면 그 빈을 씁니다.
 */
@Configuration
public class ClockConfig {

    @Bean
    @ConditionalOnMissingBean(Clock.class)
    public Clock clock() {
        return Clock.systemUTC();
    }
}
