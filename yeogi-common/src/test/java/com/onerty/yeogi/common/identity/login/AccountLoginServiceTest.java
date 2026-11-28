package com.onerty.yeogi.common.identity.login;

import com.nimbusds.jwt.SignedJWT;
import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.identity.TestKeys;
import com.onerty.yeogi.common.identity.account.AdminUser;
import com.onerty.yeogi.common.identity.account.AdminUserRepository;
import com.onerty.yeogi.common.identity.account.HostCredential;
import com.onerty.yeogi.common.identity.account.HostCredentialRepository;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.user.Host;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** 호스트·관리자 로그인 서비스(BR1.1~BR1.4, NFR6.4, NFR6.7, NFR6.16). 리포지토리 대역으로 DB 없이 실행합니다. */
class AccountLoginServiceTest {

    private static final String PASSWORD = "Host-Passw0rd!";
    private static final PasswordEncoder REAL = new BCryptPasswordEncoder(4);
    private static final String HASH = REAL.encode(PASSWORD);

    @TempDir
    Path dir;

    private HostCredentialRepository hosts;
    private AdminUserRepository admins;
    private PasswordEncoder encoder;
    private TokenIssuer issuer;
    private AccountLoginService service;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() {
        TestKeys.write(dir, "kid-1", 2048);
        hosts = mock(HostCredentialRepository.class);
        admins = mock(AdminUserRepository.class);
        encoder = spy(REAL);
        issuer = spy(new TokenIssuer(TestKeys.load(dir, "kid-1"), Clock.systemUTC()));
        service = new AccountLoginService(hosts, admins, encoder, issuer);
        clearInvocations(encoder);
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger("identity.login")).addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger("identity.login")).detachAppender(logs);
    }

    private static HostCredential credential(long id, long hostId) {
        Host host = new Host();
        host.setId(hostId);
        HostCredential credential = new HostCredential(host, "host.one", HASH, LocalDateTime.now());
        ReflectionTestUtils.setField(credential, "id", id);
        return credential;
    }

    private static void assertRejected(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(YeogiException.class,
                e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.INVALID_CREDENTIALS));
    }

    @Test
    void hostLoginIssuesHostTokenWithHostId() throws Exception {
        when(hosts.findByLoginId("host.one")).thenReturn(Optional.of(credential(12, 7)));
        TokenResponse response = service.loginHost(new LoginRequest("host.one", PASSWORD));
        assertThat(response.expiresIn()).isEqualTo(1800);
        var claims = SignedJWT.parse(response.accessToken()).getJWTClaimsSet();
        assertThat(claims.getSubject()).isEqualTo("12");
        assertThat(claims.getStringClaim("typ")).isEqualTo("HOST");
        assertThat(claims.getClaim("hostId")).isEqualTo(7L);
        assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage)
                .containsExactly("identity.login result=success type=HOST subject=12");
    }

    @Test
    void adminLoginIssuesAdminToken() throws Exception {
        AdminUser admin = new AdminUser("Admin", HASH, LocalDateTime.now());
        ReflectionTestUtils.setField(admin, "id", 3L);
        when(admins.findByLoginId("Admin")).thenReturn(Optional.of(admin));
        var claims = SignedJWT.parse(service.loginAdmin(new LoginRequest("Admin", PASSWORD)).accessToken())
                .getJWTClaimsSet();
        assertThat(claims.getStringClaim("typ")).isEqualTo("ADMIN");
        assertThat(claims.getClaims()).doesNotContainKey("hostId");
    }

    @Test
    void unknownAccountAndWrongPasswordFailTheSameWayAndStillCompare() {
        when(hosts.findByLoginId("host.one")).thenReturn(Optional.of(credential(12, 7)));
        assertRejected(() -> service.loginHost(new LoginRequest("nobody", PASSWORD)));
        assertRejected(() -> service.loginHost(new LoginRequest("host.one", "wrong-password")));
        verify(encoder, times(2)).matches(anyString(), anyString());
        verify(issuer, never()).issueAccess(any(), anyLong(), any());
    }

    @Test
    void malformedInputsFailWithoutLookup() {
        for (LoginRequest request : new LoginRequest[]{null, new LoginRequest(null, PASSWORD),
                new LoginRequest("host.one", null), new LoginRequest("host.one", ""),
                new LoginRequest("ab", PASSWORD), new LoginRequest("bad id!", PASSWORD),
                new LoginRequest("host.one", "가".repeat(25))}) {
            assertRejected(() -> service.loginHost(request));
        }
        verifyNoInteractions(hosts);
        verify(encoder, times(7)).matches(anyString(), anyString());
        assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage)
                .contains("identity.login result=failure type=HOST reason=invalid_format",
                        "identity.login result=failure type=HOST reason=too_long");
    }

    @Test
    void seventyTwoBytePasswordIsCheckedButSeventyThreeIsNot() {
        when(hosts.findByLoginId("host.one")).thenReturn(Optional.of(credential(12, 7)));
        assertRejected(() -> service.loginHost(new LoginRequest("host.one", "a".repeat(72))));
        verify(hosts).findByLoginId("host.one");
        clearInvocations(hosts);
        assertRejected(() -> service.loginHost(new LoginRequest("host.one", "a".repeat(73))));
        verifyNoInteractions(hosts);
    }

    @Test
    void failureLogsHaveNoPasswordOrLoginId() {
        assertRejected(() -> service.loginAdmin(new LoginRequest("secret.admin", "S3cret-Passw0rd")));
        assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage)
                .containsExactly("identity.login result=failure type=ADMIN reason=unknown_or_mismatch")
                .noneMatch(line -> line.contains("S3cret") || line.contains("secret.admin"));
    }

    @Test
    void failureExceptionDoesNotLogThroughGlobalHandler() {
        YeogiException exception = AccountLoginService.invalidCredentials();
        assertThat(exception.getErrorType()).isEqualTo(ErrorType.INVALID_CREDENTIALS);
        exception.getLogConsumer().accept("would be a WARN with stack trace");
        assertThat(exception.getParameters()).isNullOrEmpty();
    }

    @Test
    void unreadableRequestIsRecordedAsInvalidFormat() {
        service.recordUnreadableRequest(com.onerty.yeogi.common.identity.token.TokenType.ADMIN);
        verify(encoder).matches(anyString(), anyString());
        assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage)
                .containsExactly("identity.login result=failure type=ADMIN reason=invalid_format");
    }
}
