package com.onerty.yeogi.batch.reservation;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 미결제 만료 작업의 주기 실행(U6 BR1.1, FR9.1).
 *
 * <p>기동 러너(날짜별 객실 생성)가 모두 끝난 뒤({@link ApplicationReadyEvent}) 스레드 하나짜리 스케줄러에 고정 지연으로 등록합니다.
 * 그래서 두 작업의 실행 생성이 겹치지 않고, 같은 프로세스에서 만료 실행끼리도 겹치지 않습니다(NFR 설계 리뷰 1차 F-1, NFR3.22).
 * 실행마다 고유한 {@code runAt} 파라미터를 줘 새 작업 실행을 만듭니다. 시작에 실패하면 ERROR를 남기고 한 번만 다시 시도합니다.</p>
 */
@Component
@ConditionalOnProperty(prefix = "yeogi.batch.reservation-expiry", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ReservationExpireScheduler {

    static final Duration RETRY_DELAY = Duration.ofSeconds(10);
    private static final Logger log = LoggerFactory.getLogger(ReservationExpireTasklet.LOGGER_NAME);

    private final JobLauncher jobLauncher;
    private final Job job;
    private final ReservationExpiryProperties properties;
    private final Clock clock;
    private final AtomicLong sequence = new AtomicLong();
    private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    /** 다시 시도하기 전 대기. 시험이 줄입니다. */
    Duration retryDelay = RETRY_DELAY;

    public ReservationExpireScheduler(JobLauncher jobLauncher, @Qualifier("reservationExpireJob") Job job,
                                      ReservationExpiryProperties properties, Clock clock) {
        this.jobLauncher = jobLauncher;
        this.job = job;
        this.properties = properties;
        this.clock = clock;
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("reservation-expire-");
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        scheduler.initialize();
        scheduler.scheduleWithFixedDelay(this::runWithRetry, clock.instant().plus(properties.initialDelay()), properties.fixedDelay());
    }

    void runWithRetry() {
        if (launch()) {
            return;
        }
        try {
            Thread.sleep(retryDelay.toMillis());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return;
        }
        launch();
    }

    boolean launch() {
        try {
            jobLauncher.run(job, new JobParametersBuilder()
                    .addLong("runAt", clock.millis())
                    .addLong("seq", sequence.incrementAndGet())
                    .toJobParameters());
            return true;
        } catch (Exception failure) {
            log.error("reservation.expire result=launch_failed error={}", failure.getClass().getSimpleName());
            return false;
        }
    }

    @PreDestroy
    public void stop() {
        scheduler.shutdown();
    }
}
