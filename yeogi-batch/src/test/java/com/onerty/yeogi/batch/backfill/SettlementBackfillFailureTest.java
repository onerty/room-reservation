package com.onerty.yeogi.batch.backfill;

import com.onerty.yeogi.batch.room.RoomGenerationJobRunner;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventRecorder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import static com.onerty.yeogi.batch.backfill.BackfillFixture.WINDOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

/** 기록 실패와 순번 빈틈(U7 NFR7.83, NFR7.84). 작업 단위의 격리·FAILED는 {@link SettlementBackfillJobTest}가 확인합니다. */
@SpringBootTest(properties = "yeogi.batch.settlement-backfill.operation-started-at=" + BackfillFixture.STARTED_AT)
class SettlementBackfillFailureTest {

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;
    @MockitoSpyBean private SettlementEventRecorder recorder;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ReservationBackfill backfill;
    @Autowired private TransactionTemplate tx;

    private BackfillFixture fx;

    @BeforeEach
    void setUp() {
        fx = BackfillFixture.create(jdbc);
    }

    @AfterEach
    void tearDown() {
        fx.cleanUp();
    }

    @Test
    void failureBeforeTheInsertLeavesNoGap() {
        long id = fx.legacy().create();
        long next = fx.legacy().create();
        long sequence = fx.probeSequence();
        tx.executeWithoutResult(s -> doThrow(new DataAccessResourceFailureException("injected"))
                .when(recorder).record(any(), any(), eq(id), any(), any()));
        assertThatThrownBy(() -> backfill.backfillOne(id, WINDOW)).isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(fx.events(id)).isZero();

        backfill.backfillOne(next, WINDOW);
        assertThat(fx.sequence(next)).isEqualTo(sequence + 1);
    }

    @Test
    void rollbackAfterTheInsertLeavesExactlyOneGapAndTheRerunRecords() {
        long id = fx.legacy().create();
        long sequence = fx.probeSequence();
        tx.executeWithoutResult(s -> doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new DataAccessResourceFailureException("injected after insert");
        }).when(recorder).record(any(), any(), eq(id), any(), any()));
        assertThatThrownBy(() -> backfill.backfillOne(id, WINDOW)).isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(fx.events(id)).isZero();

        tx.executeWithoutResult(s -> doCallRealMethod().when(recorder).record(any(), any(), eq(id), any(), any()));
        assertThat(backfill.backfillOne(id, WINDOW).result()).isEqualTo(BackfillOutcome.Result.RECORDED);
        assertThat(fx.events(id)).isEqualTo(1);
        assertThat(fx.sequence(id)).isEqualTo(sequence + 2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM settlement_event WHERE sequence = ?", Integer.class, sequence + 1)).isZero();
    }
}
