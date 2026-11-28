package com.onerty.yeogi.customer.user;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * 실제 SMS 연동 전까지 개발자가 인증번호를 확인할 수 있도록, 허용된 환경에서만 인증번호를 로그에 남깁니다.
 * yeogi.certification.log-code=true(local·dev 프로필 기본값)일 때만 남기고, prod 프로필이 켜져 있으면 설정과 관계없이 남기지 않습니다.
 */
@Slf4j
@Component
public class CertificationCodeLogger {

    static final String PROD_PROFILE = "prod";

    private final boolean enabled;

    public CertificationCodeLogger(@Value("${yeogi.certification.log-code:false}") boolean logCode, Environment environment) {
        this.enabled = logCode && !environment.acceptsProfiles(Profiles.of(PROD_PROFILE));
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void log(String phoneNumber, String code) {
        if (enabled) {
            log.info("[개발용] {} 인증번호: {}", mask(phoneNumber), code);
        }
    }

    static String mask(String phoneNumber) {
        if (phoneNumber == null || phoneNumber.length() <= 4) {
            return "****";
        }
        return "*".repeat(phoneNumber.length() - 4) + phoneNumber.substring(phoneNumber.length() - 4);
    }
}
