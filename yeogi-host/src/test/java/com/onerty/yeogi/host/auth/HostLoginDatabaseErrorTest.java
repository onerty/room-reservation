package com.onerty.yeogi.host.auth;

import com.onerty.yeogi.common.exception.GlobalExceptionHandler;
import com.onerty.yeogi.common.identity.login.AccountLoginService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 로그인 중 DB 오류는 401로 감추지 않고 공통 처리기의 500으로 돌려줍니다(NFR6.15). DB 없이 실행합니다. */
class HostLoginDatabaseErrorTest {

    @Test
    void databaseFailureIsServerErrorNotUnauthorized() throws Exception {
        AccountLoginService service = mock(AccountLoginService.class);
        when(service.loginHost(any())).thenThrow(new DataAccessResourceFailureException("connection refused"));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new HostAuthController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(post("/api/v1/host/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"host.one\",\"password\":\"host-password-1\"}"))
                .andExpect(status().isInternalServerError());
    }
}
