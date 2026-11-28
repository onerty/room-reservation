package com.onerty.yeogi.common.identity.login;

/** 호스트·관리자 로그인 요청(계약 C5). 값 검사는 {@link AccountLoginService}가 합니다. */
public record LoginRequest(String loginId, String password) {
}
