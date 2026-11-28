package com.onerty.yeogi.customer.auth;

import com.onerty.yeogi.common.identity.token.InvalidTokenException;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.identity.token.TokenType;
import com.onerty.yeogi.common.identity.token.TokenVerifier;
import com.onerty.yeogi.common.identity.token.VerifiedToken;
import com.onerty.yeogi.customer.auth.dto.JwtPayload;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 고객 토큰 어댑터(U3, BR2.2~BR2.4). 서명과 검증은 공통 RS256 발급·검증기가 합니다.
 * 접근 토큰은 typ=CUSTOMER(sub=user_id, 30분), 갱신 토큰은 typ=REFRESH(7일)입니다.
 */
@Component
public class JwtTokenProvider {

    private final TokenIssuer issuer;
    private final TokenVerifier verifier;

    public JwtTokenProvider(TokenIssuer issuer, TokenVerifier verifier) {
        this.issuer = issuer;
        this.verifier = verifier;
    }

    public String generateAccessToken(JwtPayload jwtPayload) {
        return issuer.issueAccess(TokenType.CUSTOMER, jwtPayload.userId(), null);
    }

    public String generateRefreshToken(JwtPayload jwtPayload) {
        return issuer.issueRefresh(jwtPayload.userId());
    }

    /** 접근 토큰(CUSTOMER)을 검증합니다. 실패하면 비어 있습니다. */
    public Optional<VerifiedToken> verifyAccess(String token) {
        return verify(token, TokenType.CUSTOMER);
    }

    /** 갱신 토큰(REFRESH)을 검증합니다. 실패하면 비어 있습니다. */
    public Optional<VerifiedToken> verifyRefresh(String token) {
        return verify(token, TokenType.REFRESH);
    }

    private Optional<VerifiedToken> verify(String token, TokenType type) {
        try {
            return Optional.of(verifier.verify(token, type));
        } catch (InvalidTokenException e) {
            return Optional.empty();
        }
    }
}
