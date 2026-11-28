package com.onerty.yeogi.common.identity.seed;

import com.onerty.yeogi.common.identity.account.AdminUserRepository;
import com.onerty.yeogi.common.identity.account.HostCredentialRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 시드(BR4.3, BR5.1, NFR6.3, NFR6.12, NFR6.14). 실제 MySQL 검증 스키마(V4 적용)가 필요합니다. 행은 지우지 않습니다. */
@SpringBootTest
class IdentitySeederIntegrationTest {

    @Autowired
    private HostCredentialRepository hosts;
    @Autowired
    private AdminUserRepository admins;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbc;

    private IdentitySeeder seeder(IdentitySeeder.AccountType type, Map<String, String> env) {
        return new IdentitySeeder(type, env::get, hosts, admins, entityManager, passwordEncoder, transactionManager,
                Clock.systemUTC());
    }

    private static String unique(String prefix) {
        return prefix + "." + UUID.randomUUID().toString().substring(0, 8);
    }

    private long newHost() {
        long id = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);
        jdbc.update("INSERT INTO host (host_id) VALUES (?)", id);
        return id;
    }

    @Test
    void createsAdminOnceAndNeverOverwrites() {
        String loginId = unique("Admin");
        Map<String, String> env = new HashMap<>(Map.of(IdentitySeeder.ADMIN_LOGIN_ID, loginId,
                IdentitySeeder.ADMIN_PASSWORD, "first-password"));
        assertThat(seeder(IdentitySeeder.AccountType.ADMIN, env).seed()).isTrue();
        String hash = jdbc.queryForObject("SELECT password_hash FROM admin_user WHERE login_id = ?", String.class, loginId);
        assertThat(hash).startsWith("$2").doesNotContain("first-password");
        assertThat(passwordEncoder.matches("first-password", hash)).isTrue();

        env.put(IdentitySeeder.ADMIN_PASSWORD, "second-password");
        assertThat(seeder(IdentitySeeder.AccountType.ADMIN, env).seed()).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_user WHERE login_id = ?", Integer.class, loginId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT password_hash FROM admin_user WHERE login_id = ?", String.class, loginId))
                .isEqualTo(hash);
    }

    @Test
    void loginIdIsCaseSensitive() {
        String base = unique("case");
        seeder(IdentitySeeder.AccountType.ADMIN, Map.of(IdentitySeeder.ADMIN_LOGIN_ID, base.toUpperCase(),
                IdentitySeeder.ADMIN_PASSWORD, "first-password")).seed();
        assertThat(seeder(IdentitySeeder.AccountType.ADMIN, Map.of(IdentitySeeder.ADMIN_LOGIN_ID, base,
                IdentitySeeder.ADMIN_PASSWORD, "first-password")).seed()).isTrue();
    }

    @Test
    void createsHostCredentialForExistingHost() {
        long hostId = newHost();
        String loginId = unique("host");
        Map<String, String> env = Map.of(IdentitySeeder.HOST_ID, Long.toString(hostId),
                IdentitySeeder.HOST_LOGIN_ID, loginId, IdentitySeeder.HOST_PASSWORD, "host-password");
        assertThat(seeder(IdentitySeeder.AccountType.HOST, env).seed()).isTrue();
        assertThat(seeder(IdentitySeeder.AccountType.HOST, env).seed()).isFalse();
        assertThat(jdbc.queryForObject("SELECT host_id FROM host_credential WHERE login_id = ?", Long.class, loginId))
                .isEqualTo(hostId);
    }

    @Test
    void unknownHostAndSecondLoginIdForSameHostFail() {
        long missing = ThreadLocalRandom.current().nextLong(9_100_000_000L, 9_900_000_000L);
        String loginId = unique("ghost");
        assertThatThrownBy(() -> seeder(IdentitySeeder.AccountType.HOST, Map.of(IdentitySeeder.HOST_ID,
                Long.toString(missing), IdentitySeeder.HOST_LOGIN_ID, loginId, IdentitySeeder.HOST_PASSWORD,
                "host-password")).seed()).hasMessageContaining("does not exist");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM host_credential WHERE login_id = ?", Integer.class, loginId))
                .isZero();

        long hostId = newHost();
        seeder(IdentitySeeder.AccountType.HOST, Map.of(IdentitySeeder.HOST_ID, Long.toString(hostId),
                IdentitySeeder.HOST_LOGIN_ID, unique("first"), IdentitySeeder.HOST_PASSWORD, "host-password")).seed();
        assertThatThrownBy(() -> seeder(IdentitySeeder.AccountType.HOST, Map.of(IdentitySeeder.HOST_ID,
                Long.toString(hostId), IdentitySeeder.HOST_LOGIN_ID, unique("second"), IdentitySeeder.HOST_PASSWORD,
                "host-password")).seed()).hasMessageContaining("already has a different login id");
    }
}
