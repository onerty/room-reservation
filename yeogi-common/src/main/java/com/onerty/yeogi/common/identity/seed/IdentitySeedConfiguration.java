package com.onerty.yeogi.common.identity.seed;

import com.onerty.yeogi.common.identity.account.AdminUserRepository;
import com.onerty.yeogi.common.identity.account.HostCredentialRepository;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;

/**
 * 시드 빈(logical-components 2절). host 앱은 {@code HOST}, admin 앱은 {@code ADMIN}을 설정합니다.
 * 키 빈에 의존하지 않으므로 {@code IdentityConfiguration}과 순서가 얽히지 않습니다.
 */
@Configuration
@ConditionalOnProperty(prefix = "yeogi.identity.seed", name = "account-type")
public class IdentitySeedConfiguration {

    @Bean
    public IdentitySeeder identitySeeder(@Value("${yeogi.identity.seed.account-type}") IdentitySeeder.AccountType type,
                                         Environment environment, HostCredentialRepository hosts,
                                         AdminUserRepository admins, EntityManager entityManager,
                                         PasswordEncoder passwordEncoder, PlatformTransactionManager transactionManager,
                                         ObjectProvider<Clock> clock) {
        return new IdentitySeeder(type, environment::getProperty, hosts, admins, entityManager, passwordEncoder,
                transactionManager, clock.getIfAvailable(Clock::systemUTC));
    }
}
