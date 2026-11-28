package com.onerty.yeogi.common.identity.seed;

import com.onerty.yeogi.common.identity.account.AdminUser;
import com.onerty.yeogi.common.identity.account.AdminUserRepository;
import com.onerty.yeogi.common.identity.account.HostCredentialRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 시드 검증과 분기(BR5.1, BR5.2, NFR6.12, NFR6.14). 리포지토리·트랜잭션 대역으로 DB 없이 실행합니다. */
class IdentitySeederTest {

    private final Map<String, String> env = new HashMap<>();
    private HostCredentialRepository hosts;
    private AdminUserRepository admins;

    @BeforeEach
    void setUp() {
        hosts = mock(HostCredentialRepository.class);
        admins = mock(AdminUserRepository.class);
    }

    private IdentitySeeder seeder(IdentitySeeder.AccountType type) {
        PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
        when(tx.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        doAnswer(invocation -> null).when(tx).commit(any(TransactionStatus.class));
        return new IdentitySeeder(type, env::get, hosts, admins, mock(EntityManager.class),
                new BCryptPasswordEncoder(4), tx, Clock.systemUTC());
    }

    @Test
    void skipsWhenNoVariableIsSet() {
        assertThat(seeder(IdentitySeeder.AccountType.ADMIN).seed()).isFalse();
        assertThat(seeder(IdentitySeeder.AccountType.HOST).seed()).isFalse();
        verifyNoInteractions(admins, hosts);
    }

    @Test
    void failsWhenOnlySomeVariablesAreSet() {
        env.put(IdentitySeeder.ADMIN_LOGIN_ID, "admin");
        assertThatThrownBy(() -> seeder(IdentitySeeder.AccountType.ADMIN).seed())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("needs all of");
        env.clear();
        env.put(IdentitySeeder.HOST_ID, "1");
        env.put(IdentitySeeder.HOST_PASSWORD, "long-enough-pw");
        assertThatThrownBy(() -> seeder(IdentitySeeder.AccountType.HOST).seed())
                .hasMessageContaining(IdentitySeeder.HOST_LOGIN_ID);
    }

    @Test
    void rejectsShortAndLongPasswordsWithoutLeakingThem() {
        env.put(IdentitySeeder.ADMIN_LOGIN_ID, "admin");
        env.put(IdentitySeeder.ADMIN_PASSWORD, "short7!");
        assertThatThrownBy(() -> seeder(IdentitySeeder.AccountType.ADMIN).seed())
                .hasMessageContaining("8 to 72 bytes").hasMessageNotContaining("short7!");
        env.put(IdentitySeeder.ADMIN_PASSWORD, "p".repeat(73));
        assertThatThrownBy(() -> seeder(IdentitySeeder.AccountType.ADMIN).seed()).hasMessageContaining("8 to 72 bytes");
    }

    @Test
    void rejectsBadLoginIdAndHostId() {
        env.put(IdentitySeeder.ADMIN_LOGIN_ID, "bad id");
        env.put(IdentitySeeder.ADMIN_PASSWORD, "long-enough-pw");
        assertThatThrownBy(() -> seeder(IdentitySeeder.AccountType.ADMIN).seed()).hasMessageContaining("must match");
        env.clear();
        env.put(IdentitySeeder.HOST_ID, "zero");
        env.put(IdentitySeeder.HOST_LOGIN_ID, "host.one");
        env.put(IdentitySeeder.HOST_PASSWORD, "long-enough-pw");
        assertThatThrownBy(() -> seeder(IdentitySeeder.AccountType.HOST).seed()).hasMessageContaining("positive integer");
    }

    @Test
    void existingAdminIsLeftUntouched() {
        env.put(IdentitySeeder.ADMIN_LOGIN_ID, "admin");
        env.put(IdentitySeeder.ADMIN_PASSWORD, "long-enough-pw");
        when(admins.findByLoginId("admin")).thenReturn(Optional.of(new AdminUser("admin", "h", LocalDateTime.now())));
        assertThat(seeder(IdentitySeeder.AccountType.ADMIN).seed()).isFalse();
        verify(admins, never()).saveAndFlush(any());
    }

    @Test
    void duplicateRaceIsTreatedAsAlreadyCreated() {
        env.put(IdentitySeeder.ADMIN_LOGIN_ID, "admin");
        env.put(IdentitySeeder.ADMIN_PASSWORD, "long-enough-pw");
        when(admins.findByLoginId("admin")).thenReturn(Optional.empty(),
                Optional.of(new AdminUser("admin", "h", LocalDateTime.now())));
        when(admins.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("Duplicate entry"));
        assertThat(seeder(IdentitySeeder.AccountType.ADMIN).seed()).isFalse();
    }

    @Test
    void otherIntegrityViolationStillFails() {
        env.put(IdentitySeeder.ADMIN_LOGIN_ID, "admin");
        env.put(IdentitySeeder.ADMIN_PASSWORD, "long-enough-pw");
        when(admins.findByLoginId("admin")).thenReturn(Optional.empty());
        when(admins.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("something else"));
        assertThatThrownBy(() -> seeder(IdentitySeeder.AccountType.ADMIN).seed())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void newAdminIsStoredAsBcryptHash() {
        env.put(IdentitySeeder.ADMIN_LOGIN_ID, "admin");
        env.put(IdentitySeeder.ADMIN_PASSWORD, "long-enough-pw");
        when(admins.findByLoginId("admin")).thenReturn(Optional.empty());
        when(admins.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        assertThat(seeder(IdentitySeeder.AccountType.ADMIN).seed()).isTrue();
        verify(admins).saveAndFlush(argThat(admin -> admin.getPasswordHash().startsWith("$2")
                && !admin.getPasswordHash().contains("long-enough-pw")));
    }
}
