package com.onerty.yeogi.customer.user;

import com.onerty.yeogi.common.exception.GlobalExceptionHandler;
import com.onerty.yeogi.customer.term.AgreementRepository;
import com.onerty.yeogi.customer.term.TermRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.concurrent.TimeUnit;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #48 인증번호 발송·확인 요청의 값 누락은 500이 아니라 400(a0002). 기존 성공·실패(CU3·CU4)는 그대로. */
class UserControllerCertificationTest {

    private static final String PATH = "/api/users/v1/phone/certification";
    private static final String PHONE = "01012345678";

    private StringRedisTemplate redis;
    private ValueOperations<String, String> values;
    private MockMvc mvc;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        UserService service = new UserService(mock(UserRepository.class), mock(AgreementRepository.class),
                mock(TermRepository.class), mock(NicknameRepository.class), redis, mock(CertificationCodeLogger.class),
                mock(PasswordEncoder.class));
        mvc = MockMvcBuilders.standaloneSetup(new UserController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    private ResultActions verifyBody(String body) throws Exception {
        var request = post(PATH).contentType(MediaType.APPLICATION_JSON);
        return mvc.perform(body == null ? request : request.content(body));
    }

    private static void assertMissing(ResultActions result) throws Exception {
        result.andExpect(status().isBadRequest()).andExpect(jsonPath("$.meta.code").value("a0002"));
    }

    @Test
    void sendWithPhoneNumberReturns200AndStoresCode() throws Exception {
        mvc.perform(get(PATH).param("phoneNumber", PHONE)).andExpect(status().isOk());
        verify(values).set(eq(PHONE), anyString(), eq(5L), eq(TimeUnit.MINUTES));
    }

    @Test
    void sendWithoutOrBlankPhoneNumberReturns400() throws Exception {
        assertMissing(mvc.perform(get(PATH)));
        assertMissing(mvc.perform(get(PATH).param("phoneNumber", "")));
        assertMissing(mvc.perform(get(PATH).param("phoneNumber", "   ")));
        verify(values, never()).set(anyString(), anyString(), anyLong(), any(TimeUnit.class));
    }

    @Test
    void verifyWithCorrectCodeReturns200AndDeletesKey() throws Exception {
        when(values.get(PHONE)).thenReturn("1234");
        verifyBody("{\"phoneNumber\":\"" + PHONE + "\",\"certificationNumber\":\"1234\"}").andExpect(status().isOk());
        verify(redis).delete(PHONE);
    }

    @Test
    void verifyWithWrongCodeKeepsReturning401() throws Exception {
        when(values.get(PHONE)).thenReturn("1234");
        verifyBody("{\"phoneNumber\":\"" + PHONE + "\",\"certificationNumber\":\"0000\"}")
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.meta.code").value("a0003"));
        verify(redis, never()).delete(anyString());
    }

    @Test
    void verifyWithMissingFieldsOrBodyReturns400() throws Exception {
        assertMissing(verifyBody("{\"phoneNumber\":\"" + PHONE + "\"}"));
        assertMissing(verifyBody("{\"phoneNumber\":\"" + PHONE + "\",\"certificationNumber\":null}"));
        assertMissing(verifyBody("{\"phoneNumber\":\"" + PHONE + "\",\"certificationNumber\":\"  \"}"));
        assertMissing(verifyBody("{\"certificationNumber\":\"1234\"}"));
        assertMissing(verifyBody("{\"phoneNumber\":\"\",\"certificationNumber\":\"1234\"}"));
        assertMissing(verifyBody("{}"));
        assertMissing(verifyBody(null));
        verify(values, never()).get(anyString());
    }
}
