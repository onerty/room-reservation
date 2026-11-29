package com.onerty.yeogi.batch.backfill;

import com.onerty.yeogi.batch.room.RoomGenerationJobRunner;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 켜면 기동 뒤 작업이 한 번 실행되고, 전제가 맞지 않아 FAILED여도 앱이 계속 돕니다(U7 BR1.1, NFR7.77, NFR7.80).
 * T를 주지 않아 사건은 기록되지 않습니다.
 */
@SpringBootTest(properties = "yeogi.batch.settlement-backfill.enabled=true")
@DirtiesContext
class SettlementBackfillEnabledTest {

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;

    @Autowired private ApplicationContext context;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void runsOnceAfterStartupAndKeepsTheAppRunningWhenRefused() {
        assertThat(context.getBeansOfType(SettlementBackfillRunner.class)).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM BATCH_STEP_EXECUTION WHERE STEP_NAME = 'settlementBackfillStep' "
                + "AND STATUS = 'FAILED' AND EXIT_MESSAGE LIKE '%MISSING_START%'", Integer.class)).isEqualTo(1);
    }
}
