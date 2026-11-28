package com.onerty.yeogi.customer.user;

import com.onerty.yeogi.common.user.User;
import com.onerty.yeogi.customer.user.dto.UserSignupRequest;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UserMapperTest {

    private final PasswordEncoder encoder = new BCryptPasswordEncoder();

    @Test
    void storesBcryptHashInsteadOfRawPassword() {
        UserSignupRequest dto = new UserSignupRequest(0, "nick", "01012345678", "M", "19900101",
                List.of(), "guest@example.com", "Passw0rd!");

        User user = UserMapper.from(dto, encoder);

        assertThat(user.getUserPassword()).isNotEqualTo("Passw0rd!").startsWith("$2");
        assertThat(encoder.matches("Passw0rd!", user.getUserPassword())).isTrue();
        assertThat(user.getUserIdentifier()).isEqualTo("guest@example.com");
        assertThat(user.getNickname()).isEqualTo("nick");
    }
}
