package com.onerty.yeogi.common.identity.login;

/** 호스트·관리자 로그인 응답(계약 C5 TokenResponse). */
public record TokenResponse(String accessToken, long expiresIn) {
}
