package com.onerty.yeogi.common.identity.token;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.onerty.yeogi.common.identity.TestKeys;
import com.onerty.yeogi.common.identity.key.IdentityKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 토큰 발급(계약 C4, BR2.1, BR2.4, NFR6.1). DB 없이 실행합니다. */
class TokenIssuerTest {

    static final Instant NOW = Instant.parse("2026-11-30T15:00:00.700Z");

    @TempDir
    Path dir;

    private TokenIssuer issuer;

    @BeforeEach
    void setUp() {
        TestKeys.write(dir, "kid-1", 2048);
        IdentityKeys keys = TestKeys.load(dir, "kid-1");
        issuer = new TokenIssuer(keys, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void hostTokenCarriesContractClaims() throws Exception {
        SignedJWT jwt = SignedJWT.parse(issuer.issueAccess(TokenType.HOST, 12, 7L));
        assertThat(jwt.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.RS256);
        assertThat(jwt.getHeader().getKeyID()).isEqualTo("kid-1");
        JWTClaimsSet claims = jwt.getJWTClaimsSet();
        assertThat(claims.getIssuer()).isEqualTo("yeogi-identity");
        assertThat(claims.getSubject()).isEqualTo("12");
        assertThat(claims.getStringClaim("typ")).isEqualTo("HOST");
        assertThat(claims.getClaim("hostId")).isEqualTo(7L);
        assertThat(claims.getIssueTime().toInstant()).isEqualTo(Instant.parse("2026-11-30T15:00:00Z"));
        assertThat(claims.getExpirationTime().toInstant()).isEqualTo(Instant.parse("2026-11-30T15:30:00Z"));
        assertThat(UUID.fromString(claims.getJWTID()).version()).isEqualTo(4);
    }

    @Test
    void adminAndCustomerTokensHaveNoHostId() throws Exception {
        for (TokenType type : new TokenType[]{TokenType.ADMIN, TokenType.CUSTOMER}) {
            JWTClaimsSet claims = SignedJWT.parse(issuer.issueAccess(type, 3, null)).getJWTClaimsSet();
            assertThat(claims.getStringClaim("typ")).isEqualTo(type.name());
            assertThat(claims.getClaims()).doesNotContainKey("hostId");
        }
    }

    @Test
    void refreshTokenLastsSevenDays() throws Exception {
        JWTClaimsSet claims = SignedJWT.parse(issuer.issueRefresh(42)).getJWTClaimsSet();
        assertThat(claims.getStringClaim("typ")).isEqualTo("REFRESH");
        assertThat(claims.getSubject()).isEqualTo("42");
        assertThat(claims.getExpirationTime().toInstant()).isEqualTo(Instant.parse("2026-12-07T15:00:00Z"));
    }

    @Test
    void hostIdIsRequiredForHostOnly() {
        assertThatThrownBy(() -> issuer.issueAccess(TokenType.HOST, 1, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> issuer.issueAccess(TokenType.ADMIN, 1, 7L)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> issuer.issueAccess(TokenType.REFRESH, 1, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> issuer.issueAccess(TokenType.ADMIN, 0, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void everyTokenHasItsOwnJti() throws Exception {
        String a = SignedJWT.parse(issuer.issueAccess(TokenType.ADMIN, 1, null)).getJWTClaimsSet().getJWTID();
        String b = SignedJWT.parse(issuer.issueAccess(TokenType.ADMIN, 1, null)).getJWTClaimsSet().getJWTID();
        assertThat(a).isNotEqualTo(b);
        assertThat(issuer.accessTokenLifetimeSeconds()).isEqualTo(1800);
    }
}
