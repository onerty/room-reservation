package com.onerty.yeogi.batch.backfill;

import com.onerty.yeogi.batch.room.RoomGenerationJobRunner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;

/** 대상 1,000건 한 번의 실행 시간(U7 NFR8.23). 목표 60초, 실패 조건 600초입니다. */
@SpringBootTest(properties = "yeogi.batch.settlement-backfill.operation-started-at=" + BackfillFixture.STARTED_AT)
class SettlementBackfillPerformanceTest {

    private static final int TARGETS = 1_000;

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private JobLauncher jobLauncher;
    @Autowired @Qualifier("settlementBackfillJob") private Job job;

    private BackfillFixture fx;

    @BeforeEach
    void setUp() {
        fx = BackfillFixture.create(jdbc);
        for (int i = 0; i < TARGETS; i++) {
            fx.legacy().create();
        }
    }

    @AfterEach
    void tearDown() {
        fx.cleanUp();
    }

    @Test
    void thousandTargets() throws Exception {
        long started = System.nanoTime();
        JobExecution execution = jobLauncher.run(job, new JobParametersBuilder().addLong("test", System.nanoTime()).toJobParameters());
        double seconds = (System.nanoTime() - started) / 1e9;
        System.out.printf("[perf] settlement backfill targets=%d seconds=%.2f%n", TARGETS, seconds);
        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(execution.getStepExecutions().iterator().next().getWriteCount()).isEqualTo(TARGETS);
        assertThat(seconds).isLessThan(600);
    }
}
