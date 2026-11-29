package com.onerty.yeogi.batch.backfill;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * 켠 경우에만 생기는 초기 반영 실행기(U7 BR1.1, NFR7.77). 기동이 끝난 뒤 한 번 실행합니다.
 * 만료 스케줄러보다 먼저 실행해 두 작업의 실행 생성이 겹치지 않습니다. 결과가 FAILED여도 배치 앱은 종료하지 않습니다.
 */
@Component
@ConditionalOnProperty(prefix = "yeogi.batch.settlement-backfill", name = "enabled", havingValue = "true")
public class SettlementBackfillRunner {

    private static final Logger log = LoggerFactory.getLogger(SettlementBackfillTasklet.LOGGER_NAME);

    private final JobLauncher jobLauncher;
    private final Job job;
    private final Clock clock;

    public SettlementBackfillRunner(JobLauncher jobLauncher, @Qualifier("settlementBackfillJob") Job job, Clock clock) {
        this.jobLauncher = jobLauncher;
        this.job = job;
        this.clock = clock;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public void run() {
        try {
            JobExecution execution = jobLauncher.run(job,
                    new JobParametersBuilder().addLong("runAt", clock.millis()).toJobParameters());
            if (execution.getStatus() != BatchStatus.COMPLETED) {
                log.error("settlement.backfill result=job_failed status={}", execution.getStatus());
            }
        } catch (Exception failure) {
            log.error("settlement.backfill result=launch_failed error={}", failure.getClass().getSimpleName());
        }
    }
}
