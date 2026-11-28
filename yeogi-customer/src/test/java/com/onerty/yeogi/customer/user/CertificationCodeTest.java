package com.onerty.yeogi.customer.user;

import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;
import java.util.random.RandomGenerator;

import static org.assertj.core.api.Assertions.assertThat;

/** #47 인증번호 범위(1000~9999)와 자릿수. */
class CertificationCodeTest {

    /** nextInt(bound)가 정해진 값을 내고, 받은 bound를 기록하는 생성기. */
    private static final class FixedRandom implements RandomGenerator {
        private final int value;
        private int lastBound = -1;

        FixedRandom(int value) {
            this.value = value;
        }

        @Override
        public int nextInt(int bound) {
            lastBound = bound;
            return value;
        }

        @Override
        public long nextLong() {
            throw new UnsupportedOperationException();
        }
    }

    @Test
    void lowestDrawGivesMinimumCode() {
        FixedRandom random = new FixedRandom(0);
        assertThat(CertificationCode.generate(random)).isEqualTo("1000");
        assertThat(random.lastBound).isEqualTo(9000);
    }

    @Test
    void highestDrawGivesMaximumCode() {
        FixedRandom random = new FixedRandom(8999);
        assertThat(CertificationCode.generate(random)).isEqualTo("9999");
        assertThat(random.lastBound).isEqualTo(9000);
    }

    @Test
    void secureRandomCodesAreAlwaysFourDigitsInRange() {
        SecureRandom random = new SecureRandom();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 20_000; i++) {
            String code = CertificationCode.generate(random);
            assertThat(code).matches("[1-9][0-9]{3}");
            assertThat(Integer.parseInt(code)).isBetween(CertificationCode.MIN, CertificationCode.MAX);
            seen.add(code);
        }
        // 9000개 값에서 20000번 뽑으면 기대 고유값은 약 8000개입니다. 한쪽으로 몰리지 않는지만 느슨하게 봅니다.
        assertThat(seen).hasSizeGreaterThan(7000);
    }
}
