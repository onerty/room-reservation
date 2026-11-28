package com.onerty.yeogi.common.identity;

import com.onerty.yeogi.common.identity.account.AdminUserRepository;
import com.onerty.yeogi.common.identity.account.HostCredentialRepository;
import com.onerty.yeogi.common.identity.key.IdentityKeys;
import com.onerty.yeogi.common.identity.key.SigningKeyLoader;
import com.onerty.yeogi.common.identity.login.AccountLoginService;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.identity.token.TokenVerifier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;

/**
 * 키·토큰·로그인 빈(logical-components 2절). 컴포넌트 스캔 순서와 관계없도록 속성 조건 하나로 묶습니다.
 * customer·host·admin은 {@code yeogi.identity.enabled=true}이고, 세 키 변수가 모두 필수입니다.
 */
@Slf4j
@Configuration
@ConditionalOnProperty(prefix = "yeogi.identity", name = "enabled", havingValue = "true")
public class IdentityConfiguration {

    @Bean
    public IdentityKeys identityKeys(@Value("${yeogi.identity.jwt.private-key-file:}") String privateKeyFile,
                                     @Value("${yeogi.identity.jwt.kid:}") String kid,
                                     @Value("${yeogi.identity.jwt.public-keys-dir:}") String publicKeysDir) {
        IdentityKeys keys = SigningKeyLoader.load(privateKeyFile, kid, publicKeysDir);
        log.info("identity.key loaded kid={} publicKeys={}", keys.signingKid(), keys.publicKeys().size());
        return keys;
    }

    @Bean
    public TokenIssuer tokenIssuer(IdentityKeys keys, ObjectProvider<Clock> clock) {
        return new TokenIssuer(keys, clock.getIfAvailable(Clock::systemUTC));
    }

    @Bean
    public TokenVerifier tokenVerifier(IdentityKeys keys, ObjectProvider<Clock> clock) {
        return new TokenVerifier(keys, clock.getIfAvailable(Clock::systemUTC));
    }

    @Bean
    public AccountLoginService accountLoginService(HostCredentialRepository hosts, AdminUserRepository admins,
                                                   PasswordEncoder passwordEncoder, TokenIssuer tokenIssuer) {
        return new AccountLoginService(hosts, admins, passwordEncoder, tokenIssuer);
    }
}
