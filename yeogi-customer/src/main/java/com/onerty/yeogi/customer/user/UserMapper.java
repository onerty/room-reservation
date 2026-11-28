package com.onerty.yeogi.customer.user;

import com.onerty.yeogi.customer.auth.dto.JwtPayload;
import com.onerty.yeogi.customer.user.dto.UserSignupRequest;
import com.onerty.yeogi.common.user.User;
import org.springframework.security.crypto.password.PasswordEncoder;

// yeogi-customer 모듈 내의 UserMapper 클래스
public class UserMapper {
    /** 비밀번호는 passwordEncoder로 해시해서 저장합니다(#16). */
    public static User from(UserSignupRequest dto, PasswordEncoder passwordEncoder) {
        return User.builder()
                .userType(dto.signupType())
                .nickname(dto.nick())
                .phoneNumber(dto.phoneNumber())
                .gender(dto.gender())
                .birthDate(dto.birth())
                .userIdentifier(dto.uid())
                .userPassword(passwordEncoder.encode(dto.upw()))
                .build();
    }

    public static JwtPayload toJwtPayload(User user) {
        return new JwtPayload(user.getUserId(), user.getUserIdentifier());
    }
}
