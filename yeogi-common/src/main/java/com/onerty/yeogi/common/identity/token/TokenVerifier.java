package com.onerty.yeogi.common.identity.token;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.onerty.yeogi.common.identity.key.IdentityKeys;

import java.security.interfaces.RSAPublicKey;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

/**
 * 공통 토큰 검증기(security-design 2절). 단계와 기준은 정산 서비스 검증기(U8 {@code auth.py})와 같습니다:
 * alg RS256과 kid → kid 표의 공개 키로 서명 → iss → exp(여유 0초) → iat(미래 30초까지) → 필수 클레임 → 기대 typ.
 */
public class TokenVerifier {

    static final Duration IAT_LEEWAY = Duration.ofSeconds(30);
    static final int MAX_SUBJECT_LENGTH = 64;

    private final Map<String, RSASSAVerifier> verifiers = new HashMap<>();
    private final Clock clock;

    public TokenVerifier(IdentityKeys keys, Clock clock) {
        this.clock = clock;
        for (Map.Entry<String, RSAPublicKey> entry : keys.publicKeys().entrySet()) {
            verifiers.put(entry.getKey(), new RSASSAVerifier(entry.getValue()));
        }
    }

    public VerifiedToken verify(String token, TokenType expectedType) {
        if (token == null || token.isBlank()) {
            throw new InvalidTokenException("missing");
        }
        SignedJWT jwt;
        try {
            jwt = SignedJWT.parse(token);
        } catch (ParseException e) {
            throw new InvalidTokenException("malformed");
        }
        JWSHeader header = jwt.getHeader();
        if (!JWSAlgorithm.RS256.equals(header.getAlgorithm())) {
            throw new InvalidTokenException("algorithm");
        }
        String kid = header.getKeyID();
        if (kid == null) {
            throw new InvalidTokenException("missing_kid");
        }
        RSASSAVerifier verifier = verifiers.get(kid);
        if (verifier == null) {
            throw new InvalidTokenException("unknown_kid");
        }
        try {
            if (!jwt.verify(verifier)) {
                throw new InvalidTokenException("signature");
            }
        } catch (JOSEException e) {
            throw new InvalidTokenException("signature");
        }
        JWTClaimsSet claims;
        try {
            claims = jwt.getJWTClaimsSet();
        } catch (ParseException e) {
            throw new InvalidTokenException("malformed");
        }
        if (!TokenIssuer.ISSUER.equals(claims.getIssuer())) {
            throw new InvalidTokenException("issuer");
        }
        Date expiration = claims.getExpirationTime();
        Date issuedAt = claims.getIssueTime();
        if (expiration == null || issuedAt == null || claims.getJWTID() == null) {
            throw new InvalidTokenException("missing_claim");
        }
        Instant now = clock.instant();
        if (!expiration.toInstant().isAfter(now)) {
            throw new InvalidTokenException("expired");
        }
        if (issuedAt.toInstant().isAfter(now.plus(IAT_LEEWAY))) {
            throw new InvalidTokenException("issued_in_future");
        }
        String subject = claims.getSubject();
        if (subject == null || subject.isEmpty() || subject.length() > MAX_SUBJECT_LENGTH) {
            throw new InvalidTokenException("subject");
        }
        TokenType type = typeOf(claims);
        if (type != expectedType) {
            throw new InvalidTokenException("type");
        }
        Long hostId = hostIdOf(claims, type);
        return new VerifiedToken(type, subject, hostId, expiration.toInstant());
    }

    private static TokenType typeOf(JWTClaimsSet claims) {
        if (!(claims.getClaim("typ") instanceof String value)) {
            throw new InvalidTokenException("missing_claim");
        }
        try {
            return TokenType.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new InvalidTokenException("type");
        }
    }

    private static Long hostIdOf(JWTClaimsSet claims, TokenType type) {
        Object value = claims.getClaim("hostId");
        if (type != TokenType.HOST) {
            return null;
        }
        if (value instanceof Number number && !(value instanceof Double) && !(value instanceof Float)
                && number.longValue() > 0) {
            return number.longValue();
        }
        throw new InvalidTokenException("host_id");
    }
}
