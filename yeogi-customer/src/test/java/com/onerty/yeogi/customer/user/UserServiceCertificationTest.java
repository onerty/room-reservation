package com.onerty.yeogi.customer.user;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.customer.term.AgreementRepository;
import com.onerty.yeogi.customer.term.TermRepository;
import com.onerty.yeogi.customer.user.dto.VerifyCertificationRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class UserServiceCertificationTest {

    private static final String PHONE = "01012345678";

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private CertificationCodeLogger codeLogger;
    private UserService userService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        codeLogger = mock(CertificationCodeLogger.class);
        userService = new UserService(mock(UserRepository.class), mock(AgreementRepository.class),
                mock(TermRepository.class), mock(NicknameRepository.class), redisTemplate, codeLogger,
                mock(org.springframework.security.crypto.password.PasswordEncoder.class));
    }

    @Test
    void sendCertificationStoresCodeButDoesNotReturnIt() {
        String message = userService.sendCertification(PHONE);

        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(valueOps).set(eq(PHONE), code.capture(), eq(5L), eq(TimeUnit.MINUTES));
        assertThat(code.getValue()).matches("[1-9][0-9]{3}");
        assertThat(message).isEqualTo(UserService.CERTIFICATION_SENT_MESSAGE)
                .doesNotContain(code.getValue())
                .doesNotContain(PHONE);
        verify(codeLogger).log(PHONE, code.getValue());
    }

    @Test
    void sendCertificationNeverReturnsCodeAcrossManyCodes() {
        for (int i = 0; i < 200; i++) {
            assertThat(userService.sendCertification(PHONE)).doesNotContainPattern("[0-9]");
        }
    }

    @Test
    void verifyCertificationWithCorrectCodeDeletesKey() {
        when(valueOps.get(PHONE)).thenReturn("1234");

        userService.verifyCertification(new VerifyCertificationRequest(PHONE, " 1234 "));

        verify(redisTemplate).delete(PHONE);
    }

    @Test
    void verifyCertificationWithWrongCodeFailsAndKeepsKey() {
        when(valueOps.get(PHONE)).thenReturn("1234");

        assertThatThrownBy(() -> userService.verifyCertification(new VerifyCertificationRequest(PHONE, "0000")))
                .isInstanceOfSatisfying(YeogiException.class,
                        e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.SMS_AUTH_FAILED));
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    void verifyCertificationAfterExpiryFails() {
        when(valueOps.get(PHONE)).thenReturn(null);

        assertThatThrownBy(() -> userService.verifyCertification(new VerifyCertificationRequest(PHONE, "1234")))
                .isInstanceOfSatisfying(YeogiException.class,
                        e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.SMS_AUTH_FAILED));
        verify(redisTemplate, never()).delete(anyString());
    }
}
