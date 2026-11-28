package com.onerty.yeogi.common.identity.token;

import java.time.Instant;

/**
 * 검증을 통과한 토큰의 값.
 *
 * @param type      typ
 * @param subject   sub(10진 문자열)
 * @param hostId    HOST일 때만 값이 있음
 * @param expiresAt exp(로그아웃 블랙리스트 남은 시간 계산에 씀)
 */
public record VerifiedToken(TokenType type, String subject, Long hostId, Instant expiresAt) {
}
