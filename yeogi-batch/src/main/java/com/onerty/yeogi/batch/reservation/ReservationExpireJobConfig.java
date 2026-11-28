package com.onerty.yeogi.batch.reservation;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.support.transaction.ResourcelessTransactionManager;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 미결제 만료 작업(U6, ADR-010). 이름은 기존 {@code ReservationExpireJob}을 유지합니다(기준선 BA1).
 *
 * <p>단계 하나(Tasklet)입니다. 단계에는 리소스 없는 트랜잭션 관리자를 직접 넘겨 DB 작업을 묶지 않고, 건별 트랜잭션은
 * {@code ReservationExpiry}가 엽니다. 이 관리자를 빈으로 등록하면 Boot의 JPA 트랜잭션 관리자 자동 구성이 물러나므로 빈으로 두지 않습니다.</p>
 */
@Configuration
@EnableConfigurationProperties(ReservationExpiryProperties.class)
public class ReservationExpireJobConfig {

    public static final String JOB_NAME = "ReservationExpireJob";
    public static final String STEP_NAME = "reservationExpireStep";

    @Bean
    public Job reservationExpireJob(JobRepository jobRepository, Step reservationExpireStep) {
        return new JobBuilder(JOB_NAME, jobRepository).start(reservationExpireStep).build();
    }

    @Bean
    public Step reservationExpireStep(JobRepository jobRepository, ReservationExpireTasklet tasklet) {
        return new StepBuilder(STEP_NAME, jobRepository).tasklet(tasklet, new ResourcelessTransactionManager()).build();
    }
}
