package com.onerty.yeogi.customer.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.user.User;
import com.onerty.yeogi.customer.auth.dto.LoginRequest;
import com.onerty.yeogi.customer.auth.dto.LoginResponse;
import com.onerty.yeogi.customer.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AuthServiceLoginTest {

    private static final String EMAIL = "guest@example.com";
    private static final String PASSWORD = "Passw0rd!";

    private static final PasswordEncoder ENCODER = new BCryptPasswordEncoder();
    private static final String HASH = ENCODER.encode(PASSWORD);

    private UserRepository userRepository;
    private JwtTokenProvider tokenProvider;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        tokenProvider = mock(JwtTokenProvider.class);
        when(tokenProvider.generateAccessToken(any())).thenReturn("access-token");
        when(tokenProvider.generateRefreshToken(any())).thenReturn("refresh-token");
        authService = new AuthService(userRepository, tokenProvider, mock(StringRedisTemplate.class), ENCODER);
    }

    private static User user() {
        return User.builder().userId(42L).userType(0).nickname("행복한여우").phoneNumber("01012345678")
                .gender("M").birthDate("19900101").userIdentifier(EMAIL).userPassword(HASH).build();
    }

    @Test
    void returnsTokensAndUserSummaryOnly() throws Exception {
        when(userRepository.findByUserIdentifier(EMAIL)).thenReturn(Optional.of(user()));

        LoginResponse response = authService.login(new LoginRequest(EMAIL, PASSWORD));

        assertThat(response.accessToken()).isEqualTo("access-token");
        assertThat(response.refreshToken()).isEqualTo("refresh-token");
        assertThat(response.user()).isEqualTo(new LoginResponse.LoginUser(42L, EMAIL, "행복한여우", 0));

        JsonNode json = new ObjectMapper().valueToTree(response);
        assertThat(fieldNames(json)).containsExactly("accessToken", "refreshToken", "user");
        assertThat(fieldNames(json.get("user"))).containsExactly("userId", "userIdentifier", "nickname", "userType");
        assertThat(json.toString()).doesNotContain(PASSWORD, HASH, "01012345678", "19900101");
    }

    @Test
    void wrongPasswordIsRejected() {
        when(userRepository.findByUserIdentifier(EMAIL)).thenReturn(Optional.of(user()));

        assertThatThrownBy(() -> authService.login(new LoginRequest(EMAIL, "wrong")))
                .isInstanceOfSatisfying(YeogiException.class,
                        e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.INVALID_PASSWORD));
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void unknownUserIsRejected() {
        when(userRepository.findByUserIdentifier(EMAIL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.login(new LoginRequest(EMAIL, PASSWORD)))
                .isInstanceOfSatisfying(YeogiException.class,
                        e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.USER_NOT_FOUND));
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void userWithoutOptionalProfileFieldsStillMaps() {
        User minimal = User.builder().userId(7L).userIdentifier(EMAIL).userPassword(HASH).build();
        when(userRepository.findByUserIdentifier(EMAIL)).thenReturn(Optional.of(minimal));

        LoginResponse response = authService.login(new LoginRequest(EMAIL, PASSWORD));

        assertThat(response.user()).isEqualTo(new LoginResponse.LoginUser(7L, EMAIL, null, 0));
        assertThat(new ObjectMapper().valueToTree(response).toString()).doesNotContain(PASSWORD);
    }

    @Test
    void plaintextStoredPasswordNoLongerMatches() {
        User legacy = User.builder().userId(1L).userIdentifier(EMAIL).userPassword(PASSWORD).build();
        when(userRepository.findByUserIdentifier(EMAIL)).thenReturn(Optional.of(legacy));

        assertThatThrownBy(() -> authService.login(new LoginRequest(EMAIL, PASSWORD)))
                .isInstanceOfSatisfying(YeogiException.class,
                        e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.INVALID_PASSWORD));
        verifyNoInteractions(tokenProvider);
    }

    @Test
    void submittingTheStoredHashItselfIsRejected() {
        when(userRepository.findByUserIdentifier(EMAIL)).thenReturn(Optional.of(user()));

        assertThatThrownBy(() -> authService.login(new LoginRequest(EMAIL, HASH)))
                .isInstanceOfSatisfying(YeogiException.class,
                        e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.INVALID_PASSWORD));
    }

    @Test
    void missingPasswordIsRejectedWithoutError() {
        when(userRepository.findByUserIdentifier(EMAIL)).thenReturn(Optional.of(user()));

        assertThatThrownBy(() -> authService.login(new LoginRequest(EMAIL, null)))
                .isInstanceOfSatisfying(YeogiException.class,
                        e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.INVALID_PASSWORD));
        assertThatThrownBy(() -> authService.login(new LoginRequest(EMAIL, "")))
                .isInstanceOfSatisfying(YeogiException.class,
                        e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.INVALID_PASSWORD));
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
