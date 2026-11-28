package com.onerty.yeogi.common.identity;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.onerty.yeogi.common.identity.account.AdminUserRepository;
import com.onerty.yeogi.common.identity.account.HostCredentialRepository;
import com.onerty.yeogi.common.identity.seed.IdentitySeeder;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** 시작 로그 한 줄(NFR6.17): 키 적재는 kid와 공개 키 개수만, 시드는 계정 종류와 결과만 남깁니다. DB 없이 실행합니다. */
class IdentityStartupLogTest {

    @TempDir
    Path dir;

    private static List<String> capture(Class<?> loggerOwner, String loggerName, Runnable action) {
        Logger logger = (Logger) (loggerName == null ? LoggerFactory.getLogger(loggerOwner) : LoggerFactory.getLogger(loggerName));
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            action.run();
        } finally {
            logger.detachAppender(appender);
        }
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    void keyLoadLogsKidAndPublicKeyCountOnly() {
        TestKeys.write(dir, "kid-1", 2048);
        String privatePath = dir.resolve("kid-1.private.pem").toString();
        List<String> lines = capture(IdentityConfiguration.class, null, () -> new IdentityConfiguration()
                .identityKeys(privatePath, "kid-1", dir.resolve("public").toString()));
        assertThat(lines).containsExactly("identity.key loaded kid=kid-1 publicKeys=1");
    }

    @Test
    void seedSkipLogsOneLine() {
        Supplier<IdentitySeeder> seeder = () -> new IdentitySeeder(IdentitySeeder.AccountType.ADMIN, Map.<String, String>of()::get,
                mock(HostCredentialRepository.class), mock(AdminUserRepository.class), mock(EntityManager.class),
                new BCryptPasswordEncoder(4), mock(PlatformTransactionManager.class), Clock.systemUTC());
        assertThat(capture(null, "identity.seed", () -> seeder.get().seed()))
                .containsExactly("identity.seed type=ADMIN skipped=true");
    }
}
