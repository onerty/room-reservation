package com.onerty.yeogi.customer.user;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class CertificationCodeLoggerTest {

    private ListAppender<ILoggingEvent> appender;
    private Logger logger;

    @BeforeEach
    void attachAppender() {
        logger = (Logger) LoggerFactory.getLogger(CertificationCodeLogger.class);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(appender);
    }

    @Test
    void logsMaskedPhoneAndCodeWhenEnabled() {
        new CertificationCodeLogger(true, new MockEnvironment()).log("01012345678", "4821");

        assertThat(appender.list).singleElement()
                .extracting(ILoggingEvent::getFormattedMessage)
                .asString()
                .contains("4821", "*******5678")
                .doesNotContain("01012345678");
    }

    @Test
    void logsNothingWhenDisabled() {
        CertificationCodeLogger codeLogger = new CertificationCodeLogger(false, new MockEnvironment());
        codeLogger.log("01012345678", "4821");

        assertThat(codeLogger.isEnabled()).isFalse();
        assertThat(appender.list).isEmpty();
    }

    @Test
    void prodProfileWinsOverEnabledFlag() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("dev", "prod");
        CertificationCodeLogger codeLogger = new CertificationCodeLogger(true, env);
        codeLogger.log("01012345678", "4821");

        assertThat(codeLogger.isEnabled()).isFalse();
        assertThat(appender.list).isEmpty();
    }

    @Test
    void masksShortOrMissingPhoneNumberCompletely() {
        assertThat(CertificationCodeLogger.mask(null)).isEqualTo("****");
        assertThat(CertificationCodeLogger.mask("1234")).isEqualTo("****");
        assertThat(CertificationCodeLogger.mask("12345")).isEqualTo("*2345");
    }

    @Test
    void applicationYamlEnablesLoggingOnlyForLocalAndDevProfiles() {
        assertThat(enabledFor()).isFalse();
        assertThat(enabledFor("local")).isTrue();
        assertThat(enabledFor("dev")).isTrue();
        assertThat(enabledFor("prod")).isFalse();
        assertThat(enabledFor("dev", "prod")).isFalse();
    }

    private boolean enabledFor(String... profiles) {
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(LoggerOnly.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .logStartupInfo(false)
                .profiles(profiles)
                .run()) {
            return ctx.getBean(CertificationCodeLogger.class).isEnabled();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @Import(CertificationCodeLogger.class)
    static class LoggerOnly {
    }
}
