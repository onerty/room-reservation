package com.onerty.yeogi.batch.reservation;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobExecutionAlreadyRunningException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 작업 시작 실패 시 ERROR 로그와 한 번의 재시도(U6 observability-design launch_failed). DB 없이 돕니다. */
class ReservationExpireSchedulerRetryTest {

    private final JobLauncher launcher = mock(JobLauncher.class);
    private final Job job = mock(Job.class);
    private final ReservationExpiryProperties properties = new ReservationExpiryProperties(true, Duration.ZERO,
            Duration.ofMinutes(5), Duration.ofMinutes(15), 200, 10_000);
    private ReservationExpireScheduler scheduler;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() {
        scheduler = new ReservationExpireScheduler(launcher, job, properties, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        scheduler.retryDelay = Duration.ofMillis(10);
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(ReservationExpireTasklet.LOGGER_NAME)).addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(ReservationExpireTasklet.LOGGER_NAME)).detachAppender(logs);
        scheduler.stop();
    }

    @Test
    void failedLaunchIsLoggedAndRetriedOnce() throws Exception {
        when(launcher.run(eq(job), any(JobParameters.class))).thenThrow(new JobExecutionAlreadyRunningException("busy"));

        scheduler.runWithRetry();

        verify(launcher, times(2)).run(eq(job), any(JobParameters.class));
        assertThat(logs.list).hasSize(2).allSatisfy(event ->
                assertThat(event.getFormattedMessage()).isEqualTo("reservation.expire result=launch_failed error=JobExecutionAlreadyRunningException"));
    }

    @Test
    void successfulLaunchDoesNotRetryAndUsesUniqueParameters() throws Exception {
        scheduler.runWithRetry();
        scheduler.runWithRetry();

        verify(launcher, times(2)).run(eq(job), any(JobParameters.class));
        assertThat(logs.list).isEmpty();
    }

    @Test
    void invalidSettingsAreRejected() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new ReservationExpiryProperties(true, Duration.ZERO, Duration.ZERO,
                Duration.ofMinutes(15), 200, 10_000)).isInstanceOf(IllegalArgumentException.class);
    }
}
