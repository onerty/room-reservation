package com.onerty.yeogi.customer.auth;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.GlobalExceptionHandler;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.user.User;
import com.onerty.yeogi.customer.auth.dto.LoginResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** POST /api/users/v1/auth/token 응답 JSON 형식(#17). 실제 MVC 직렬화를 거치고 서비스는 목으로 둡니다. */
class AuthControllerLoginTest {

    private AuthService authService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        authService = mock(AuthService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new AuthController(authService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void responseContainsTokensAndUserSummaryWithoutPassword() throws Exception {
        User user = User.builder().userId(42L).userType(0).nickname("행복한여우").phoneNumber("01012345678")
                .userIdentifier("guest@example.com").userPassword("Passw0rd!").build();
        when(authService.login(any())).thenReturn(LoginResponse.of("access-token", "refresh-token", user));

        mockMvc.perform(post("/api/users/v1/auth/token").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"guest@example.com\",\"password\":\"Passw0rd!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").value("access-token"))
                .andExpect(jsonPath("$.data.refreshToken").value("refresh-token"))
                .andExpect(jsonPath("$.data.user.userId").value(42))
                .andExpect(jsonPath("$.data.user.nickname").value("행복한여우"))
                .andExpect(jsonPath("$.data.user.userPassword").doesNotExist())
                .andExpect(jsonPath("$.data.user.phoneNumber").doesNotExist())
                .andExpect(content().string(not(containsString("Passw0rd!"))));
    }

    @Test
    void wrongPasswordReturns401WithoutTokens() throws Exception {
        when(authService.login(any())).thenThrow(new YeogiException(ErrorType.INVALID_PASSWORD));

        mockMvc.perform(post("/api/users/v1/auth/token").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"guest@example.com\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.meta.code").value("b0002"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }
}
