package com.onerty.yeogi.customer.auth;

import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.identity.token.VerifiedToken;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/**
 * 고객 로그아웃 무효화 저장소(#18). 기존 방식대로 Redis에 둡니다.
 * <ul>
 *   <li>접근 토큰: 토큰 문자열을 키로, 값 {@code BLACKLISTED}를 남은 유효 시간만큼 둡니다(기존 키 형식 유지).</li>
 *   <li>갱신 토큰: 로그아웃 요청에는 갱신 토큰이 없으므로, 회원별 로그아웃 시각을 {@code logout:refresh:<userId>}에
 *       갱신 토큰 수명(7일)만큼 둡니다. 그 시각 이전에 발급된 갱신 토큰은 거부합니다.</li>
 * </ul>
 * 갱신 토큰의 발급 시각은 공통 검증기를 바꾸지 않기 위해 {@code exp - 갱신 토큰 수명}으로 계산합니다(발급기는 수명을 고정으로 씀).
 */
@Component
public class TokenRevocationStore {

    static final String BLACKLISTED = "BLACKLISTED";
    static final String REFRESH_CUTOFF_PREFIX = "logout:refresh:";

    private final StringRedisTemplate redis;

    public TokenRevocationStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** 접근 토큰을 만료 시각까지 블랙리스트에 둡니다. 남은 시간이 없으면 최소 1ms로 둡니다. */
    public void blacklistAccess(String accessToken, VerifiedToken verified, Instant now) {
        long remaining = Duration.between(now, verified.expiresAt()).toMillis();
        redis.opsForValue().set(accessToken, BLACKLISTED, Math.max(remaining, 1), TimeUnit.MILLISECONDS);
    }

    public boolean isBlacklisted(String token) {
        return Boolean.TRUE.equals(redis.hasKey(token));
    }

    /** 회원의 로그아웃 시각을 기록해, 그때까지 발급된 갱신 토큰을 모두 무효로 합니다. */
    public void revokeRefreshTokens(String subject, Instant now) {
        redis.opsForValue().set(REFRESH_CUTOFF_PREFIX + subject, Long.toString(now.toEpochMilli()),
                TokenIssuer.REFRESH_TOKEN_LIFETIME.toMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * 갱신 토큰이 로그아웃으로 무효가 됐는지 봅니다. 토큰 자체가 블랙리스트에 있거나(기존 키),
     * 발급 시각이 회원의 로그아웃 시각 이하이면 무효입니다. iat는 초 단위라 같은 초에 발급된 토큰도 무효로 봅니다.
     */
    public boolean isRefreshRevoked(String refreshToken, VerifiedToken verified) {
        if (isBlacklisted(refreshToken)) {
            return true;
        }
        String cutoff = redis.opsForValue().get(REFRESH_CUTOFF_PREFIX + verified.subject());
        if (cutoff == null) {
            return false;
        }
        Instant issuedAt = verified.expiresAt().minus(TokenIssuer.REFRESH_TOKEN_LIFETIME);
        return issuedAt.toEpochMilli() <= Long.parseLong(cutoff);
    }
}
