package com.onerty.yeogi.batch.backfill;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Instant;

/**
 * 초기 반영 설정(U7 infrastructure-specification 2절). 비밀이 아닌 실행 인자입니다.
 *
 * @param enabled            켜면 기동 뒤 한 번 실행(BR1.1)
 * @param operationStartedAt 운영 시작 시각 T. 시간대가 있는 ISO 8601이고 기본값이 없습니다(OQ6, 운영 실행 직전에 사람이 정함)
 * @param pageSize           키셋 한 페이지
 */
@ConfigurationProperties(prefix = "yeogi.batch.settlement-backfill")
public record SettlementBackfillProperties(
        @DefaultValue("false") boolean enabled,
        Instant operationStartedAt,
        @DefaultValue("200") int pageSize) {

    public SettlementBackfillProperties {
        if (pageSize < 1) {
            throw new IllegalArgumentException("invalid yeogi.batch.settlement-backfill settings");
        }
    }
}
