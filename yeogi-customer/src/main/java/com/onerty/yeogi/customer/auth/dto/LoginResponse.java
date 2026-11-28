package com.onerty.yeogi.customer.auth.dto;

import com.onerty.yeogi.common.user.User;

/**
 * 고객 로그인 응답. 회원 엔티티 대신 화면에 필요한 회원 요약만 담습니다(#17).
 * 비밀번호·전화번호·성별·생년월일은 응답에 넣지 않습니다.
 */
public record LoginResponse(
        String accessToken,
        String refreshToken,
        LoginUser user
) {

    public static LoginResponse of(String accessToken, String refreshToken, User user) {
        return new LoginResponse(accessToken, refreshToken, LoginUser.from(user));
    }

    public record LoginUser(
            Long userId,
            String userIdentifier,
            String nickname,
            int userType
    ) {
        public static LoginUser from(User user) {
            return new LoginUser(user.getUserId(), user.getUserIdentifier(), user.getNickname(), user.getUserType());
        }
    }
}
