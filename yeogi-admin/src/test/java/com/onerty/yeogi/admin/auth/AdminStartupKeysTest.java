package com.onerty.yeogi.admin.auth;

import com.onerty.yeogi.admin.YeogiAdminApplication;
import com.onerty.yeogi.common.identity.key.IdentityKeyException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.WebApplicationType;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 발급하는 앱은 키 설정이 틀리면 시작하지 않습니다(NFR6.13). host·customer도 같은 설정 클래스를 씁니다.
 * 명령행 인수로 넘겨 Gradle이 준 시스템 속성(시험 키)보다 우선하게 합니다. */
class AdminStartupKeysTest {

    private static Throwable rootCause(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    @Test
    void missingPrivateKeyStopsStartup() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(YeogiAdminApplication.class)
                .web(WebApplicationType.NONE)
                .run("--"+"yeogi.identity.jwt.private-key-file=", "--spring.main.banner-mode=off").close())
                .satisfies(error -> org.assertj.core.api.Assertions.assertThat(rootCause(error))
                        .isInstanceOf(IdentityKeyException.class)
                        .hasMessageContaining("IDENTITY_JWT_PRIVATE_KEY_FILE"));
    }

    @Test
    void wrongPublicKeyDirectoryStopsStartup() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(YeogiAdminApplication.class)
                .web(WebApplicationType.NONE)
                .run("--"+"yeogi.identity.jwt.public-keys-dir=/nonexistent/identity-keys", "--spring.main.banner-mode=off").close())
                .satisfies(error -> org.assertj.core.api.Assertions.assertThat(rootCause(error))
                        .isInstanceOf(IdentityKeyException.class)
                        .hasMessageContaining("is not a directory"));
    }
}
