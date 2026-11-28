package com.onerty.yeogi.customer.auth;

import com.onerty.yeogi.customer.YeogiCustomerApplication;
import com.onerty.yeogi.common.identity.key.IdentityKeyException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/** customer 앱은 서명 개인 키가 없으면 시작하지 않습니다(NFR6.13). 명령행 인수가 Gradle의 시험 키 속성보다 우선합니다. */
class CustomerStartupKeysTest {

    @Test
    void missingPrivateKeyStopsStartup() {
        Throwable error = catchThrowable(() -> new SpringApplicationBuilder(YeogiCustomerApplication.class)
                .web(WebApplicationType.NONE)
                .run("--yeogi.identity.jwt.private-key-file=", "--spring.main.banner-mode=off").close());
        assertThat(error).isNotNull();
        Throwable cause = error;
        while (cause != null && !(cause instanceof IdentityKeyException)) {
            cause = cause.getCause();
        }
        assertThat(cause).isInstanceOf(IdentityKeyException.class).hasMessageContaining("IDENTITY_JWT_PRIVATE_KEY_FILE");
    }
}
