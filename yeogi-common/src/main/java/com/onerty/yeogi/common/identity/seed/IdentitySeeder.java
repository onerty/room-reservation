package com.onerty.yeogi.common.identity.seed;

import com.onerty.yeogi.common.identity.account.AdminUser;
import com.onerty.yeogi.common.identity.account.AdminUserRepository;
import com.onerty.yeogi.common.identity.account.HostCredential;
import com.onerty.yeogi.common.identity.account.HostCredentialRepository;
import com.onerty.yeogi.common.identity.login.AccountLoginService;
import com.onerty.yeogi.common.user.Host;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * 환경 변수로 받은 호스트·관리자 시드 계정을, 없을 때만 만듭니다(BR5.1, BR5.2, security-design 6절).
 * 이미 있으면 비밀번호를 포함해 아무것도 바꾸지 않습니다. 비밀번호 값은 로그·예외 메시지에 넣지 않습니다(NFR6.3).
 */
public class IdentitySeeder implements ApplicationRunner {

    public enum AccountType { HOST, ADMIN }

    public static final String HOST_ID = "IDENTITY_SEED_HOST_ID";
    public static final String HOST_LOGIN_ID = "IDENTITY_SEED_HOST_LOGIN_ID";
    public static final String HOST_PASSWORD = "IDENTITY_SEED_HOST_PASSWORD";
    public static final String ADMIN_LOGIN_ID = "IDENTITY_SEED_ADMIN_LOGIN_ID";
    public static final String ADMIN_PASSWORD = "IDENTITY_SEED_ADMIN_PASSWORD";
    static final int MIN_PASSWORD_BYTES = 8;

    private static final Logger log = LoggerFactory.getLogger("identity.seed");

    private final AccountType accountType;
    private final Function<String, String> environment;
    private final HostCredentialRepository hosts;
    private final AdminUserRepository admins;
    private final EntityManager entityManager;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate readTransaction;
    private final TransactionTemplate writeTransaction;
    private final Clock clock;

    public IdentitySeeder(AccountType accountType, Function<String, String> environment,
                          HostCredentialRepository hosts, AdminUserRepository admins, EntityManager entityManager,
                          PasswordEncoder passwordEncoder, PlatformTransactionManager transactionManager, Clock clock) {
        this.accountType = accountType;
        this.environment = environment;
        this.hosts = hosts;
        this.admins = admins;
        this.entityManager = entityManager;
        this.passwordEncoder = passwordEncoder;
        this.readTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction.setReadOnly(true);
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.writeTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed();
    }

    /** 시드를 실행하고 계정을 새로 만들었는지 돌려줍니다. 변수가 없으면 {@code false}입니다. */
    public boolean seed() {
        return accountType == AccountType.HOST ? seedHost() : seedAdmin();
    }

    private boolean seedAdmin() {
        Map<String, String> values = read(ADMIN_LOGIN_ID, ADMIN_PASSWORD);
        if (values == null) {
            return false;
        }
        String loginId = requireLoginId(values.get(ADMIN_LOGIN_ID), ADMIN_LOGIN_ID);
        String password = requirePassword(values.get(ADMIN_PASSWORD), ADMIN_PASSWORD);
        if (adminExists(loginId)) {
            return done(false);
        }
        AdminUser admin = new AdminUser(loginId, passwordEncoder.encode(password), now());
        try {
            writeTransaction.executeWithoutResult(status -> admins.saveAndFlush(admin));
        } catch (DataIntegrityViolationException e) {
            // 동시에 시작한 다른 인스턴스가 먼저 만든 경우만 "이미 있음"입니다. 그 밖의 위반은 그대로 실패합니다.
            if (adminExists(loginId)) {
                return done(false);
            }
            throw e;
        }
        return done(true);
    }

    private boolean seedHost() {
        Map<String, String> values = read(HOST_ID, HOST_LOGIN_ID, HOST_PASSWORD);
        if (values == null) {
            return false;
        }
        long hostId = requireHostId(values.get(HOST_ID));
        String loginId = requireLoginId(values.get(HOST_LOGIN_ID), HOST_LOGIN_ID);
        String password = requirePassword(values.get(HOST_PASSWORD), HOST_PASSWORD);
        if (hostState(loginId, hostId)) {
            return done(false);
        }
        try {
            writeTransaction.executeWithoutResult(status -> {
                Host host = entityManager.getReference(Host.class, hostId);
                hosts.saveAndFlush(new HostCredential(host, loginId, passwordEncoder.encode(password), now()));
            });
        } catch (DataIntegrityViolationException e) {
            // 같은 loginId·같은 Host로 먼저 만들어진 경우만 "이미 있음"입니다. 충돌은 hostState가 시작 실패로 바꿉니다.
            if (hostState(loginId, hostId)) {
                return done(false);
            }
            throw e;
        }
        return done(true);
    }

    /** 같은 loginId가 같은 Host에 있으면 true(이미 있음). 충돌이나 없는 Host는 시작 실패입니다. */
    private boolean hostState(String loginId, long hostId) {
        return Boolean.TRUE.equals(readTransaction.execute(status -> {
            Optional<HostCredential> byLogin = hosts.findByLoginId(loginId);
            if (byLogin.isPresent()) {
                if (byLogin.get().hostId() != hostId) {
                    throw new IllegalStateException(HOST_LOGIN_ID + " is already used by another host");
                }
                return true;
            }
            if (hosts.findByHostId(hostId).isPresent()) {
                throw new IllegalStateException(HOST_ID + " " + hostId + " already has a different login id");
            }
            if (entityManager.find(Host.class, hostId) == null) {
                throw new IllegalStateException(HOST_ID + " " + hostId + " does not exist");
            }
            return false;
        }));
    }

    private boolean adminExists(String loginId) {
        return Boolean.TRUE.equals(readTransaction.execute(status -> admins.findByLoginId(loginId).isPresent()));
    }

    /** 변수가 모두 없으면 null(건너뜀), 일부만 있으면 시작 실패. */
    private Map<String, String> read(String... names) {
        Map<String, String> values = new java.util.LinkedHashMap<>();
        for (String name : names) {
            String value = environment.apply(name);
            if (value != null && !value.isEmpty()) {
                values.put(name, value);
            }
        }
        if (values.isEmpty()) {
            log.info("identity.seed type={} skipped=true", accountType);
            return null;
        }
        if (values.size() != names.length) {
            throw new IllegalStateException("identity seed " + accountType + " needs all of " + String.join(", ", names));
        }
        return values;
    }

    private static String requireLoginId(String value, String name) {
        if (!AccountLoginService.LOGIN_ID.matcher(value).matches()) {
            throw new IllegalStateException(name + " must match " + AccountLoginService.LOGIN_ID.pattern());
        }
        return value;
    }

    private static String requirePassword(String value, String name) {
        int bytes = value.getBytes(StandardCharsets.UTF_8).length;
        if (bytes < MIN_PASSWORD_BYTES || bytes > AccountLoginService.MAX_PASSWORD_BYTES) {
            throw new IllegalStateException(name + " must be " + MIN_PASSWORD_BYTES + " to "
                    + AccountLoginService.MAX_PASSWORD_BYTES + " bytes");
        }
        return value;
    }

    private static long requireHostId(String value) {
        try {
            long id = Long.parseLong(value);
            if (id >= 1) {
                return id;
            }
        } catch (NumberFormatException ignored) {
            // 아래에서 같은 메시지로 실패합니다.
        }
        throw new IllegalStateException(HOST_ID + " must be a positive integer");
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private boolean done(boolean created) {
        log.info("identity.seed type={} created={}", accountType, created);
        return created;
    }
}
