package com.onerty.yeogi.common.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordEncoderConfigTest {

    private final PasswordEncoder encoder = new PasswordEncoderConfig().passwordEncoder();

    @Test
    void usesBcryptWithRandomSalt() {
        String first = encoder.encode("Passw0rd!");
        String second = encoder.encode("Passw0rd!");

        assertThat(encoder).isInstanceOf(BCryptPasswordEncoder.class);
        assertThat(first).matches("^\\$2[aby]\\$10\\$.{53}$").isNotEqualTo("Passw0rd!");
        assertThat(second).isNotEqualTo(first);
        assertThat(encoder.matches("Passw0rd!", first)).isTrue();
        assertThat(encoder.matches("Passw0rd!", second)).isTrue();
    }

    @Test
    void rejectsWrongOrPlaintextStoredValue() {
        String hash = encoder.encode("Passw0rd!");

        assertThat(encoder.matches("passw0rd!", hash)).isFalse();
        assertThat(encoder.matches("Passw0rd!", "Passw0rd!")).isFalse();
        assertThat(encoder.matches("Passw0rd!", null)).isFalse();
        assertThat(encoder.matches("Passw0rd!", "")).isFalse();
    }

    @Test
    void onlyFirst72BytesAreSignificant() {
        String max = "a1!" + "x".repeat(69);
        String hash = encoder.encode(max);

        assertThat(max).hasSize(72);
        assertThat(encoder.matches(max, hash)).isTrue();
        assertThat(encoder.matches(max.substring(0, 71), hash)).isFalse();
        // BCrypt 특성: 72바이트 뒤의 값은 비교에 쓰이지 않습니다(PR 결정 사항 참고).
        assertThat(encoder.matches(max + "y", hash)).isTrue();
    }
}
