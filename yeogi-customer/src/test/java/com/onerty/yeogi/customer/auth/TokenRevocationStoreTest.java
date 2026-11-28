package com.onerty.yeogi.customer.auth;

import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.identity.token.TokenType;
import com.onerty.yeogi.common.identity.token.VerifiedToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** #18 로그아웃 무효화 규칙(남은 시간, 회원별 로그아웃 시각, 같은 초 경계). */
class TokenRevocationStoreTest {

    private static final Instant NOW = Instant.parse("2026-11-29T03:00:00.500Z");

    private StringRedisTemplate redis;
    private ValueOperations<String, String> values;
    private TokenRevocationStore store;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        store = new TokenRevocationStore(redis);
    }

    private static VerifiedToken refreshIssuedAt(String subject, Instant issuedAt) {
        return new VerifiedToken(TokenType.REFRESH, subject, null, issuedAt.plus(TokenIssuer.REFRESH_TOKEN_LIFETIME));
    }

    @Test
    void blacklistsAccessTokenForItsRemainingLifetime() {
        VerifiedToken access = new VerifiedToken(TokenType.CUSTOMER, "7", null, NOW.plus(Duration.ofMinutes(10)));
        store.blacklistAccess("at", access, NOW);
        verify(values).set("at", "BLACKLISTED", Duration.ofMinutes(10).toMillis(), TimeUnit.MILLISECONDS);
    }

    @Test
    void blacklistTtlIsAtLeastOneMillisecondAtExpiryBoundary() {
        VerifiedToken access = new VerifiedToken(TokenType.CUSTOMER, "7", null, NOW);
        store.blacklistAccess("at", access, NOW);
        verify(values).set("at", "BLACKLISTED", 1L, TimeUnit.MILLISECONDS);
    }

    @Test
    void recordsLogoutCutoffPerUserForRefreshLifetime() {
        store.revokeRefreshTokens("7", NOW);
        verify(values).set("logout:refresh:7", Long.toString(NOW.toEpochMilli()),
                TokenIssuer.REFRESH_TOKEN_LIFETIME.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Test
    void refreshTokenIsValidWhenUserNeverLoggedOut() {
        assertThat(store.isRefreshRevoked("rt", refreshIssuedAt("7", NOW.minusSeconds(60)))).isFalse();
    }

    @Test
    void refreshTokenIssuedBeforeOrInSameSecondAsLogoutIsRevoked() {
        when(values.get("logout:refresh:7")).thenReturn(Long.toString(NOW.toEpochMilli()));
        assertThat(store.isRefreshRevoked("rt", refreshIssuedAt("7", NOW.minusSeconds(60)))).isTrue();
        // iat는 초 단위로 잘립니다. 03:00:00.500 로그아웃 → iat 03:00:00 토큰도 무효
        assertThat(store.isRefreshRevoked("rt", refreshIssuedAt("7", Instant.parse("2026-11-29T03:00:00Z")))).isTrue();
    }

    @Test
    void refreshTokenIssuedAfterLogoutIsValid() {
        when(values.get("logout:refresh:7")).thenReturn(Long.toString(NOW.toEpochMilli()));
        assertThat(store.isRefreshRevoked("rt", refreshIssuedAt("7", Instant.parse("2026-11-29T03:00:01Z")))).isFalse();
    }

    @Test
    void otherUsersLogoutDoesNotAffectRefreshToken() {
        when(values.get("logout:refresh:7")).thenReturn(Long.toString(NOW.toEpochMilli()));
        assertThat(store.isRefreshRevoked("rt", refreshIssuedAt("8", NOW.minusSeconds(60)))).isFalse();
    }

    @Test
    void blacklistedRefreshTokenKeyIsStillRevoked() {
        when(redis.hasKey("rt")).thenReturn(true);
        assertThat(store.isRefreshRevoked("rt", refreshIssuedAt("7", NOW))).isTrue();
        assertThat(store.isBlacklisted("rt")).isTrue();
        assertThat(store.isBlacklisted("other")).isFalse();
    }
}
