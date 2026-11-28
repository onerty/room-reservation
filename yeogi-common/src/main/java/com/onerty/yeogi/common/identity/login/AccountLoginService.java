package com.onerty.yeogi.common.identity.login;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.identity.account.AdminUser;
import com.onerty.yeogi.common.identity.account.AdminUserRepository;
import com.onerty.yeogi.common.identity.account.HostCredential;
import com.onerty.yeogi.common.identity.account.HostCredentialRepository;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.identity.token.TokenType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 호스트·관리자 로그인(계약 C5, BR1.1~BR1.4, security-design 4절).
 *
 * <p>실패는 이유와 관계없이 같은 {@link ErrorType#INVALID_CREDENTIALS}이고, 없는 계정에도 BCrypt 비교를 한 번 합니다(NFR6.4).
 * 실패 예외의 로그 함수는 비워 두고, 기록은 {@code identity.login} 한 줄만 남깁니다(NFR6.16). DB 오류는 잡지 않습니다(NFR6.15).
 */
public class AccountLoginService {

    public static final Pattern LOGIN_ID = Pattern.compile("[A-Za-z0-9._@-]{3,64}");
    public static final int MAX_PASSWORD_BYTES = 72;

    static final String LOGGER_NAME = "identity.login";
    private static final Logger log = LoggerFactory.getLogger(LOGGER_NAME);

    private final HostCredentialRepository hosts;
    private final AdminUserRepository admins;
    private final PasswordEncoder passwordEncoder;
    private final TokenIssuer tokenIssuer;
    private final String dummyHash;

    public AccountLoginService(HostCredentialRepository hosts, AdminUserRepository admins,
                               PasswordEncoder passwordEncoder, TokenIssuer tokenIssuer) {
        this.hosts = hosts;
        this.admins = admins;
        this.passwordEncoder = passwordEncoder;
        this.tokenIssuer = tokenIssuer;
        byte[] random = new byte[24];
        new SecureRandom().nextBytes(random);
        // 없는 계정의 응답 시간을 맞추려고, 시작할 때 무작위 값을 한 번 해시해 둡니다(저장소에 고정 해시를 두지 않음).
        this.dummyHash = passwordEncoder.encode(Base64.getEncoder().encodeToString(random));
    }

    @Transactional(readOnly = true)
    public TokenResponse loginHost(LoginRequest request) {
        Optional<String> invalid = invalidInput(request);
        if (invalid.isPresent()) {
            return reject(TokenType.HOST, invalid.get());
        }
        Optional<HostCredential> account = hosts.findByLoginId(request.loginId());
        if (!matches(request.password(), account.map(HostCredential::getPasswordHash))) {
            return reject(TokenType.HOST, "unknown_or_mismatch");
        }
        HostCredential credential = account.get();
        String token = tokenIssuer.issueAccess(TokenType.HOST, credential.getId(), credential.hostId());
        log.info("identity.login result=success type=HOST subject={}", credential.getId());
        return new TokenResponse(token, tokenIssuer.accessTokenLifetimeSeconds());
    }

    @Transactional(readOnly = true)
    public TokenResponse loginAdmin(LoginRequest request) {
        Optional<String> invalid = invalidInput(request);
        if (invalid.isPresent()) {
            return reject(TokenType.ADMIN, invalid.get());
        }
        Optional<AdminUser> account = admins.findByLoginId(request.loginId());
        if (!matches(request.password(), account.map(AdminUser::getPasswordHash))) {
            return reject(TokenType.ADMIN, "unknown_or_mismatch");
        }
        AdminUser admin = account.get();
        String token = tokenIssuer.issueAccess(TokenType.ADMIN, admin.getId(), null);
        log.info("identity.login result=success type=ADMIN subject={}", admin.getId());
        return new TokenResponse(token, tokenIssuer.accessTokenLifetimeSeconds());
    }

    /** 요청 본문을 읽지 못한 경우(빈 본문, 형식이 틀린 JSON)의 실패 기록. 컨트롤러가 부릅니다. */
    public void recordUnreadableRequest(TokenType type) {
        passwordEncoder.matches("x", dummyHash);
        log.info("identity.login result=failure type={} reason=invalid_format", type);
    }

    public static YeogiException invalidCredentials() {
        return new YeogiException(ErrorType.INVALID_CREDENTIALS, message -> {
        });
    }

    private Optional<String> invalidInput(LoginRequest request) {
        if (request == null || request.loginId() == null || request.password() == null || request.password().isEmpty()
                || !LOGIN_ID.matcher(request.loginId()).matches()) {
            return Optional.of("invalid_format");
        }
        if (request.password().getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            return Optional.of("too_long");
        }
        return Optional.empty();
    }

    private boolean matches(String password, Optional<String> hash) {
        if (hash.isEmpty()) {
            passwordEncoder.matches(password, dummyHash);
            return false;
        }
        return passwordEncoder.matches(password, hash.get());
    }

    private TokenResponse reject(TokenType type, String reason) {
        if (!"unknown_or_mismatch".equals(reason)) {
            passwordEncoder.matches("x", dummyHash);
        }
        log.info("identity.login result=failure type={} reason={}", type, reason);
        throw invalidCredentials();
    }
}
