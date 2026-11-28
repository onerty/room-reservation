package com.onerty.yeogi.batch.reservation;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * 미결제 만료 배치 설정(U6 infrastructure-specification 2절). 모두 비밀이 아닌 운영값이고 기본값을 코드에 둡니다.
 *
 * @param enabled      주기 실행을 켬. 배치 시험은 build.gradle의 시험 속성으로 끕니다
 * @param initialDelay 기동 러너가 끝난 뒤 첫 실행까지
 * @param fixedDelay   직전 실행이 끝난 뒤 다음 실행까지(FR9.1, ADR-010)
 * @param grace        생성 후 만료까지(FR9.2)
 * @param pageSize     키셋 한 페이지
 * @param maxPerRun    한 실행의 전체 처리 상한
 */
@ConfigurationProperties(prefix = "yeogi.batch.reservation-expiry")
public record ReservationExpiryProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("PT0S") Duration initialDelay,
        @DefaultValue("PT5M") Duration fixedDelay,
        @DefaultValue("PT15M") Duration grace,
        @DefaultValue("200") int pageSize,
        @DefaultValue("10000") int maxPerRun) {

    public ReservationExpiryProperties {
        if (pageSize < 1 || maxPerRun < 1 || fixedDelay.isNegative() || fixedDelay.isZero() || initialDelay.isNegative()
                || grace.isNegative()) {
            throw new IllegalArgumentException("invalid yeogi.batch.reservation-expiry settings");
        }
    }
}
