package com.onerty.yeogi.customer.user;

import java.util.random.RandomGenerator;

/**
 * 휴대폰 인증번호 생성(#47). 4자리 1000~9999를 고르게 뽑습니다.
 * 운영 코드는 {@link java.security.SecureRandom}을 넘기고, 시험은 경계값을 내는 생성기를 넘깁니다.
 */
final class CertificationCode {

    static final int MIN = 1000;
    static final int MAX = 9999;

    private CertificationCode() {
    }

    static String generate(RandomGenerator random) {
        return Integer.toString(MIN + random.nextInt(MAX - MIN + 1));
    }
}
