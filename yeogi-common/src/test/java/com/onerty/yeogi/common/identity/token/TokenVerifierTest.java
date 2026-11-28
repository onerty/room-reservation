package com.onerty.yeogi.common.identity.token;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.PlainHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.onerty.yeogi.common.identity.TestKeys;
import com.onerty.yeogi.common.identity.key.IdentityKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 토큰 검증(BR2.3, BR2.4, NFR6.5, NFR6.11, NFR6.18, NFR6.19). 기준은 정산 서비스 검증기(U8)와 같습니다. */
class TokenVerifierTest {

    static final Instant NOW = Instant.parse("2026-11-30T15:00:00Z");

    @TempDir
    Path dir;

    private KeyPair pair;
    private IdentityKeys keys;
    private TokenIssuer issuer;
    private TokenVerifier verifier;

    @BeforeEach
    void setUp() {
        pair = TestKeys.write(dir, "kid-1", 2048);
        keys = TestKeys.load(dir, "kid-1");
        issuer = new TokenIssuer(keys, Clock.fixed(NOW, ZoneOffset.UTC));
        verifier = verifierAt(NOW);
    }

    private TokenVerifier verifierAt(Instant now) {
        return new TokenVerifier(keys, Clock.fixed(now, ZoneOffset.UTC));
    }

    private String sign(Consumer<JWTClaimsSet.Builder> edit, String kid, KeyPair signingPair) throws Exception {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder().issuer("yeogi-identity").subject("5")
                .claim("typ", "CUSTOMER").issueTime(Date.from(NOW)).expirationTime(Date.from(NOW.plusSeconds(1800)))
                .jwtID("j-1");
        edit.accept(claims);
        JWSHeader.Builder header = new JWSHeader.Builder(JWSAlgorithm.RS256);
        if (kid != null) {
            header.keyID(kid);
        }
        SignedJWT jwt = new SignedJWT(header.build(), claims.build());
        jwt.sign(new RSASSASigner(signingPair.getPrivate()));
        return jwt.serialize();
    }

    private String reason(String token, TokenType type) {
        try {
            verifier.verify(token, type);
        } catch (InvalidTokenException e) {
            return e.reason();
        }
        throw new AssertionError("token was accepted");
    }

    @Test
    void acceptsIssuedTokensOfExpectedType() {
        VerifiedToken host = verifier.verify(issuer.issueAccess(TokenType.HOST, 12, 7L), TokenType.HOST);
        assertThat(host).isEqualTo(new VerifiedToken(TokenType.HOST, "12", 7L, NOW.plusSeconds(1800)));
        assertThat(verifier.verify(issuer.issueRefresh(3), TokenType.REFRESH).subject()).isEqualTo("3");
    }

    @Test
    void rejectsWrongTypeForTheEndpoint() {
        assertThat(reason(issuer.issueRefresh(3), TokenType.CUSTOMER)).isEqualTo("type");
        assertThat(reason(issuer.issueAccess(TokenType.CUSTOMER, 3, null), TokenType.REFRESH)).isEqualTo("type");
        assertThat(reason(issuer.issueAccess(TokenType.HOST, 3, 1L), TokenType.CUSTOMER)).isEqualTo("type");
    }

    @Test
    void rejectsNoneAndHmacAlgorithms() throws Exception {
        String none = new PlainJWT(new PlainHeader(), new JWTClaimsSet.Builder().subject("5").build()).serialize();
        assertThat(reason(none, TokenType.CUSTOMER)).isIn("algorithm", "malformed");
        SignedJWT hs = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256).keyID("kid-1").build(),
                new JWTClaimsSet.Builder().issuer("yeogi-identity").subject("5").claim("typ", "CUSTOMER").build());
        hs.sign(new MACSigner(new byte[32]));
        assertThat(reason(hs.serialize(), TokenType.CUSTOMER)).isEqualTo("algorithm");
    }

    @Test
    void rejectsLegacyHs512CustomerToken() throws Exception {
        SignedJWT legacy = new SignedJWT(new JWSHeader(JWSAlgorithm.HS512),
                new JWTClaimsSet.Builder().subject("guest@example.com").expirationTime(Date.from(NOW.plusSeconds(60))).build());
        legacy.sign(new MACSigner("TEMP_SECRET_KEY-padded-to-64-bytes-for-hs512-signing-in-this-test".getBytes()));
        assertThat(reason(legacy.serialize(), TokenType.CUSTOMER)).isEqualTo("algorithm");
    }

    @Test
    void rejectsKidProblemsAndForeignSignature() throws Exception {
        assertThat(reason(sign(c -> { }, null, pair), TokenType.CUSTOMER)).isEqualTo("missing_kid");
        assertThat(reason(sign(c -> { }, "unknown", pair), TokenType.CUSTOMER)).isEqualTo("unknown_kid");
        assertThat(reason(sign(c -> { }, "kid-1", TestKeys.generate(2048)), TokenType.CUSTOMER)).isEqualTo("signature");
        assertThat(reason("not.a.jwt", TokenType.CUSTOMER)).isEqualTo("malformed");
        assertThat(reason("", TokenType.CUSTOMER)).isEqualTo("missing");
    }

    @Test
    void appliesClockRulesSameAsSettlementService() throws Exception {
        String token = sign(c -> { }, "kid-1", pair);
        assertThat(verifierAt(NOW.plusSeconds(1799)).verify(token, TokenType.CUSTOMER)).isNotNull();
        assertThatThrownBy(() -> verifierAt(NOW.plusSeconds(1800)).verify(token, TokenType.CUSTOMER))
                .isInstanceOf(InvalidTokenException.class).hasMessageContaining("expired");
        String future29 = sign(c -> c.issueTime(Date.from(NOW.plusSeconds(29))), "kid-1", pair);
        assertThat(verifier.verify(future29, TokenType.CUSTOMER)).isNotNull();
        String future31 = sign(c -> c.issueTime(Date.from(NOW.plusSeconds(31))), "kid-1", pair);
        assertThat(reason(future31, TokenType.CUSTOMER)).isEqualTo("issued_in_future");
    }

    @Test
    void rejectsWrongIssuerMissingClaimsAndBadSubject() throws Exception {
        assertThat(reason(sign(c -> c.issuer("other"), "kid-1", pair), TokenType.CUSTOMER)).isEqualTo("issuer");
        assertThat(reason(sign(c -> c.jwtID(null), "kid-1", pair), TokenType.CUSTOMER)).isEqualTo("missing_claim");
        assertThat(reason(sign(c -> c.claim("typ", null), "kid-1", pair), TokenType.CUSTOMER)).isEqualTo("missing_claim");
        assertThat(reason(sign(c -> c.subject("x".repeat(65)), "kid-1", pair), TokenType.CUSTOMER)).isEqualTo("subject");
        assertThat(reason(sign(c -> c.claim("typ", "ROOT"), "kid-1", pair), TokenType.CUSTOMER)).isEqualTo("type");
    }

    @Test
    void hostTokenNeedsPositiveIntegerHostId() throws Exception {
        assertThat(reason(sign(c -> c.claim("typ", "HOST"), "kid-1", pair), TokenType.HOST)).isEqualTo("host_id");
        assertThat(reason(sign(c -> c.claim("typ", "HOST").claim("hostId", "7"), "kid-1", pair), TokenType.HOST))
                .isEqualTo("host_id");
        assertThat(reason(sign(c -> c.claim("typ", "HOST").claim("hostId", 0), "kid-1", pair), TokenType.HOST))
                .isEqualTo("host_id");
    }

    @Test
    void previousKidStaysValidWhileItsPublicKeyIsPresent() throws Exception {
        KeyPair previous = TestKeys.generate(2048);
        TestKeys.writePublic(dir.resolve("public"), "kid-0", previous);
        IdentityKeys rotated = TestKeys.load(dir, "kid-1");
        String oldToken = sign(c -> { }, "kid-0", previous);
        assertThat(new TokenVerifier(rotated, Clock.fixed(NOW, ZoneOffset.UTC)).verify(oldToken, TokenType.CUSTOMER))
                .isNotNull();
        Files.delete(dir.resolve("public/kid-0.pem"));
        IdentityKeys withoutOld = TestKeys.load(dir, "kid-1");
        assertThatThrownBy(() -> new TokenVerifier(withoutOld, Clock.fixed(NOW, ZoneOffset.UTC))
                .verify(oldToken, TokenType.CUSTOMER)).hasMessageContaining("unknown_kid");
    }

    @Test
    void instancesSharingKeysVerifyEachOther() {
        TokenIssuer second = new TokenIssuer(TestKeys.load(dir, "kid-1"), Clock.fixed(NOW, ZoneOffset.UTC));
        String token = second.issueAccess(TokenType.ADMIN, 9, null);
        assertThat(verifier.verify(token, TokenType.ADMIN).subject()).isEqualTo("9");
        assertThat(Duration.between(NOW, verifier.verify(token, TokenType.ADMIN).expiresAt())).hasMinutes(30);
    }
}
