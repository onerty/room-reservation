package com.onerty.yeogi.common.identity.token;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.onerty.yeogi.common.identity.key.IdentityKeys;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Objects;
import java.util.UUID;

/**
 * RS256 공통 토큰 발급기(계약 C4, BR2.1, BR2.4). 현재 시각은 주입한 {@link Clock}에서 얻습니다(ADR-015).
 */
public class TokenIssuer {

    public static final String ISSUER = "yeogi-identity";
    public static final Duration ACCESS_TOKEN_LIFETIME = Duration.ofMinutes(30);
    public static final Duration REFRESH_TOKEN_LIFETIME = Duration.ofDays(7);

    private final IdentityKeys keys;
    private final Clock clock;
    private final RSASSASigner signer;

    public TokenIssuer(IdentityKeys keys, Clock clock) {
        this.keys = keys;
        this.clock = clock;
        this.signer = new RSASSASigner(keys.privateKey());
    }

    /** 접근 토큰(CUSTOMER·HOST·ADMIN). HOST만 hostId가 필요합니다. */
    public String issueAccess(TokenType type, long subject, Long hostId) {
        if (type == TokenType.REFRESH) {
            throw new IllegalArgumentException("use issueRefresh for refresh tokens");
        }
        if ((type == TokenType.HOST) != (hostId != null)) {
            throw new IllegalArgumentException("hostId is required for HOST tokens only");
        }
        return sign(type, subject, hostId, ACCESS_TOKEN_LIFETIME);
    }

    /** 고객 갱신 토큰(typ=REFRESH, 7일). */
    public String issueRefresh(long subject) {
        return sign(TokenType.REFRESH, subject, null, REFRESH_TOKEN_LIFETIME);
    }

    public long accessTokenLifetimeSeconds() {
        return ACCESS_TOKEN_LIFETIME.toSeconds();
    }

    private String sign(TokenType type, long subject, Long hostId, Duration lifetime) {
        if (subject < 1) {
            throw new IllegalArgumentException("subject must be positive");
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .subject(Long.toString(subject))
                .claim("typ", type.name())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(lifetime)))
                .jwtID(UUID.randomUUID().toString());
        if (hostId != null) {
            claims.claim("hostId", Objects.requireNonNull(hostId));
        }
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID(keys.signingKid())
                .type(JOSEObjectType.JWT)
                .build();
        SignedJWT jwt = new SignedJWT(header, claims.build());
        try {
            jwt.sign(signer);
        } catch (JOSEException e) {
            throw new IllegalStateException("token signing failed", e);
        }
        return jwt.serialize();
    }
}
