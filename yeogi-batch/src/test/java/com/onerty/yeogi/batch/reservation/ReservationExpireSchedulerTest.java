package com.onerty.yeogi.batch.reservation;

import com.onerty.yeogi.batch.room.RoomGenerationJobRunner;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 주기 실행(U6 BR1.1, NFR8.21, NFR3.22). 이 시험만 스케줄러를 켜고 주기를 1초로 줄입니다. 기동 러너가 끝난 뒤에 첫 실행이
 * 시작되는지, 실행마다 새 작업 실행이 생기고 서로 겹치지 않는지 봅니다. 실제 MySQL 격리 스키마가 필요합니다.
 * 스케줄러가 켜진 컨텍스트가 캐시에 남아 다른 시험의 데이터를 만료하지 않도록, 끝나면 컨텍스트를 닫습니다(코드 리뷰 1차 Major).
 */
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(properties = {"yeogi.batch.reservation-expiry.enabled=true", "yeogi.batch.reservation-expiry.fixed-delay=PT1S"})
class ReservationExpireSchedulerTest {

    /** 기동 러너가 시작·끝날 때의 마지막 작업 실행 ID. 실제 러너처럼 1초 걸리게 합니다. */
    static final AtomicLong RUNNER_START_ID = new AtomicLong(-1);
    static final AtomicLong RUNNER_END_ID = new AtomicLong(-1);

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;

    @Autowired private JdbcTemplate jdbc;

    @TestConfiguration
    static class SlowStartupRunner {
        @Bean
        ApplicationRunner slowRunner(JdbcTemplate jdbc) {
            return args -> {
                RUNNER_START_ID.set(maxExecutionId(jdbc));
                Thread.sleep(1_000);
                RUNNER_END_ID.set(maxExecutionId(jdbc));
            };
        }
    }

    static long maxExecutionId(JdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT IFNULL(MAX(JOB_EXECUTION_ID), 0) FROM BATCH_JOB_EXECUTION", Long.class);
    }

    private List<Map<String, Object>> expireRunsAfter(long executionId) {
        return jdbc.queryForList("SELECT e.JOB_EXECUTION_ID AS id, e.START_TIME AS started, e.END_TIME AS ended, e.STATUS AS status "
                + "FROM BATCH_JOB_EXECUTION e JOIN BATCH_JOB_INSTANCE i USING (JOB_INSTANCE_ID) "
                + "WHERE i.JOB_NAME = ? AND e.JOB_EXECUTION_ID > ? ORDER BY e.JOB_EXECUTION_ID",
                ReservationExpireJobConfig.JOB_NAME, executionId);
    }

    @Test
    void runsRepeatedlyAfterStartupRunnersWithoutOverlap() throws Exception {
        assertThat(RUNNER_END_ID.get()).isNotNegative();
        // 기동 러너가 도는 동안에는 만료 작업 실행이 만들어지지 않습니다(두 작업의 실행 생성이 겹치지 않음).
        assertThat(RUNNER_END_ID.get()).isEqualTo(RUNNER_START_ID.get());

        List<Map<String, Object>> runs = List.of();
        for (int i = 0; i < 100 && runs.size() < 3; i++) {
            Thread.sleep(100);
            runs = expireRunsAfter(RUNNER_END_ID.get());
        }

        assertThat(runs).hasSizeGreaterThanOrEqualTo(3);
        for (int i = 1; i < runs.size(); i++) {
            LocalDateTime previousEnd = (LocalDateTime) runs.get(i - 1).get("ended");
            LocalDateTime nextStart = (LocalDateTime) runs.get(i).get("started");
            assertThat(previousEnd).as("run %d ended", i - 1).isNotNull();
            assertThat(nextStart).as("run %d starts after the previous one ends", i).isAfterOrEqualTo(previousEnd);
        }
        assertThat(runs.subList(0, runs.size() - 1)).allSatisfy(run -> assertThat(run.get("status")).isEqualTo("COMPLETED"));
    }
}
