package com.onerty.yeogi.common.identity.token;

/**
 * 토큰의 typ 클레임. CUSTOMER·HOST·ADMIN은 계약 C4의 접근 토큰 값이고,
 * REFRESH는 고객 갱신 토큰 전용입니다(BR2.4). REFRESH는 C4 접근 토큰 목록에 없어 정산 서비스가 거부합니다.
 */
public enum TokenType {
    CUSTOMER,
    HOST,
    ADMIN,
    REFRESH
}
