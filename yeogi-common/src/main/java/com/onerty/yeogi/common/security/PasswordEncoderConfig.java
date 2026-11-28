package com.onerty.yeogi.common.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 회원·호스트·관리자 비밀번호 해시에 쓰는 공통 PasswordEncoder(BCrypt). 모든 앱이 com.onerty.yeogi를 스캔하므로
 * customer·host·admin이 같은 빈을 씁니다. spring-security-crypto만 쓰므로 이 빈 때문에 보안 필터가 켜지지는 않습니다.
 */
@Configuration
public class PasswordEncoderConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
