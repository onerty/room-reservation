package com.onerty.yeogi.batch.backfill;

import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.StepExecutionListener;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.support.transaction.ResourcelessTransactionManager;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 초기 반영 작업(U7, ADR-013). 단계 하나(Tasklet)이고, 건별 트랜잭션은 {@link ReservationBackfill}이 엽니다.
 * 리소스 없는 트랜잭션 관리자는 빈으로 두지 않습니다(U6과 같은 이유).
 */
@Configuration
@EnableConfigurationProperties(SettlementBackfillProperties.class)
public class SettlementBackfillJobConfig {

    public static final String JOB_NAME = "SettlementBackfillJob";
    public static final String STEP_NAME = "settlementBackfillStep";

    @Bean
    public Job settlementBackfillJob(JobRepository jobRepository, Step settlementBackfillStep) {
        return new JobBuilder(JOB_NAME, jobRepository).start(settlementBackfillStep).build();
    }

    @Bean
    public Step settlementBackfillStep(JobRepository jobRepository, SettlementBackfillTasklet tasklet) {
        return new StepBuilder(STEP_NAME, jobRepository)
                .tasklet(tasklet, new ResourcelessTransactionManager())
                .listener(new FailedItemsListener())
                .build();
    }

    /** 실패한 건이 있으면 단계를 FAILED로 끝냅니다(BR5.2). Tasklet이 정한 EXIT_MESSAGE는 그대로 남습니다. */
    static final class FailedItemsListener implements StepExecutionListener {
        @Override
        public ExitStatus afterStep(StepExecution stepExecution) {
            if (stepExecution.getProcessSkipCount() > 0) {
                stepExecution.setStatus(BatchStatus.FAILED);
                return ExitStatus.FAILED;
            }
            return null;
        }
    }
}
