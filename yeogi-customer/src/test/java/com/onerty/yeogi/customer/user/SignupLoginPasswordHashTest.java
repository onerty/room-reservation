package com.onerty.yeogi.customer.user;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.term.Term;
import com.onerty.yeogi.customer.auth.AuthService;
import com.onerty.yeogi.customer.auth.dto.LoginRequest;
import com.onerty.yeogi.customer.auth.dto.LoginResponse;
import com.onerty.yeogi.customer.term.TermRepository;
import com.onerty.yeogi.customer.user.dto.UserSignupRequest;
import com.onerty.yeogi.customer.user.dto.UserTermsAgreementStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 회원가입 → 저장값 → 로그인 흐름(#16). 검증용 스키마에서 실행하고 롤백합니다.
 */
@SpringBootTest
@Transactional
class SignupLoginPasswordHashTest {

    private static final String EMAIL = "b16-hash@verify.test";
    private static final String PASSWORD = "Passw0rd!";

    @Autowired private UserService userService;
    @Autowired private AuthService authService;
    @Autowired private TermRepository termRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void signupStoresHashAndLoginMatchesOnlyTheRawPassword() {
        jdbc.update("INSERT INTO terms (created_at, updated_at, content, is_required, jpa_version, title, version) "
                + "VALUES (NOW(), NOW(), 'b16', b'1', 0, 'TERMS_OF_SERVICE', 1)");
        List<UserTermsAgreementStatus> agreements = termRepository.findTermsWithLatestTermDetail().stream()
                .map(Term::getTermId)
                .map(id -> new UserTermsAgreementStatus(id, true))
                .toList();

        userService.registerUser(new UserSignupRequest(0, "b16-nick", "01016161616", "M", "19900101",
                agreements, EMAIL, PASSWORD));

        String stored = jdbc.queryForObject("SELECT user_password FROM users WHERE user_identifier = ?", String.class, EMAIL);
        assertThat(stored).isNotEqualTo(PASSWORD).matches("^\\$2[aby]\\$10\\$.{53}$");
        assertThat(passwordEncoder.matches(PASSWORD, stored)).isTrue();

        LoginResponse response = authService.login(new LoginRequest(EMAIL, PASSWORD));
        assertThat(response.accessToken()).isNotBlank();

        assertThatThrownBy(() -> authService.login(new LoginRequest(EMAIL, "Wrong0rd!")))
                .isInstanceOfSatisfying(YeogiException.class,
                        e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.INVALID_PASSWORD));
        assertThatThrownBy(() -> authService.login(new LoginRequest(EMAIL, stored)))
                .isInstanceOfSatisfying(YeogiException.class,
                        e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.INVALID_PASSWORD));
    }
}
