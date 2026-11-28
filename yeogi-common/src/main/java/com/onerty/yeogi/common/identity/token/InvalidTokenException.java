package com.onerty.yeogi.common.identity.token;

/** 토큰 검증 실패. {@code reason}은 로그용 분류이며, 토큰 문자열은 담지 않습니다(NFR6.7). */
public class InvalidTokenException extends RuntimeException {

    private final String reason;

    public InvalidTokenException(String reason) {
        super("invalid token: " + reason);
        this.reason = reason;
    }

    public String reason() {
        return reason;
    }
}
