package com.onerty.yeogi.batch.backfill;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.onerty.yeogi.batch.room.RoomGenerationJobRunner;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventRecorder;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static com.onerty.yeogi.batch.backfill.BackfillFixture.AFTER_T;
import static com.onerty.yeogi.batch.backfill.BackfillFixture.BEFORE_T;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 초기 반영 작업 전체(U7 BR1.1, BR5, NFR3.28, NFR3.29, NFR7.77, NFR7.78, NFR7.80, NFR7.90~NFR7.92). 페이지 크기 2로 실행합니다.
 * 실제 MySQL 격리 스키마가 필요합니다.
 */
@SpringBootTest(properties = {
        "yeogi.batch.settlement-backfill.operation-started-at=" + BackfillFixture.STARTED_AT,
        "yeogi.batch.settlement-backfill.page-size=2"})
class SettlementBackfillJobTest {

    private static final AtomicLong RUN = new AtomicLong();

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;
    @MockitoSpyBean private SettlementEventRecorder recorder;

    @Autowired private ApplicationContext context;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private JobLauncher jobLauncher;
    @Autowired @Qualifier("settlementBackfillJob") private Job job;
    @Autowired private BackfillTargetQuery query;
    @Autowired private ReservationBackfill backfill;

    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private BackfillFixture fx;

    @BeforeEach
    void setUp() {
        fx = BackfillFixture.create(jdbc);
        appender.start();
        ((Logger) LoggerFactory.getLogger(SettlementBackfillTasklet.LOGGER_NAME)).addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(SettlementBackfillTasklet.LOGGER_NAME)).detachAppender(appender);
        fx.cleanUp();
    }

    private JobExecution run() throws Exception {
        return jobLauncher.run(job, new JobParametersBuilder().addLong("test", System.nanoTime() + RUN.incrementAndGet()).toJobParameters());
    }

    private List<String> logs() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    private static int count(String line, String key) {
        for (String part : line.split(" ")) {
            if (part.startsWith(key + "=")) {
                return Integer.parseInt(part.substring(key.length() + 1));
            }
        }
        throw new AssertionError(key + " not in " + line);
    }

    @Test
    void runsEveryPageLogsTheSummaryAndLeavesCounts() throws Exception {
        long snapshotReview = fx.legacy().snapshot(fx.accommodationId, fx.hostId).create();
        long evented = fx.legacy().create();
        fx.paymentEvent(evented, "PAYMENT_COMPLETED");
        fx.legacy().create();
        fx.legacy().roomType(null).create();
        fx.canceled(BEFORE_T).create();
        fx.canceled(AFTER_T).snapshot(fx.accommodationId, fx.hostId).create();
        fx.legacy().checkOut(LocalDate.of(2020, 5, 1)).create();

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(logs().get(0)).isEqualTo("settlement.backfill result=start operationStartedAt=2020-06-15T00:00:00Z operationMonth=2020-06");
        String summary = logs().get(logs().size() - 1);
        assertThat(summary).startsWith("settlement.backfill result=run read=6 confirmedSnapshot=1 confirmedRestored=1 confirmedCanceled=1 "
                + "reviewSnapshot=1 reviewRestored=1 reviewUnattributed=1 missingHostLink=1 statusMismatch=0 cancelUncertain=3 "
                + "amountMismatch=0 already=0 paymentEvent=1 notTarget=0 failed=0 elapsedMs=");
        StepExecution step = execution.getStepExecutions().iterator().next();
        assertThat(List.of(step.getReadCount(), step.getWriteCount(), step.getFilterCount(), step.getProcessSkipCount()))
                .containsExactly(6L, 5L, 1L, 0L);
        assertThat(fx.events(snapshotReview)).isEqualTo(1);
        // 금액·고객·숙소 정보는 로그에 없습니다(NFR7.78).
        assertThat(String.join("\n", logs())).doesNotContain(String.valueOf(BackfillFixture.PRICE), fx.nickname,
                String.valueOf(fx.hostId));
    }

    @Test
    void rerunAddsNothing() throws Exception {
        long completed = fx.legacy().create();
        long canceled = fx.canceled(BEFORE_T).create();
        run();
        long last = fx.lastSequence();
        JobExecution again = run();
        assertThat(again.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(fx.lastSequence()).isEqualTo(last);
        assertThat(List.of(fx.events(completed), fx.events(canceled))).containsExactly(1, 1);
        String summary = logs().get(logs().size() - 1);
        assertThat(List.of(count(summary, "read"), count(summary, "already"))).containsExactly(2, 2);
    }

    @Test
    void oneFailureFailsTheJobButNotTheOthersAndTheRerunRecordsIt() throws Exception {
        long first = fx.legacy().create();
        long failing = fx.legacy().create();
        long behind = fx.legacy().create();
        tx.executeWithoutResult(s -> doThrow(new DataAccessResourceFailureException("injected 100000"))
                .when(recorder).record(eq(SettlementEventType.SETTLEMENT_BACKFILLED), any(), eq(failing), any(), any()));

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(List.of(fx.events(first), fx.events(failing), fx.events(behind))).containsExactly(1, 0, 1);
        assertThat(logs()).contains("settlement.backfill result=failed reservationId=" + failing + " error=DataAccessResourceFailureException");
        assertThat(count(logs().get(logs().size() - 1), "failed")).isEqualTo(1);
        Map<String, Object> step = jdbc.queryForMap("SELECT STATUS, EXIT_CODE, EXIT_MESSAGE, READ_COUNT, WRITE_COUNT, PROCESS_SKIP_COUNT "
                + "FROM BATCH_STEP_EXECUTION WHERE JOB_EXECUTION_ID = ?", execution.getId());
        assertThat(step).containsEntry("STATUS", "FAILED").containsEntry("EXIT_CODE", "FAILED")
                .containsEntry("READ_COUNT", 3L).containsEntry("WRITE_COUNT", 2L).containsEntry("PROCESS_SKIP_COUNT", 1L);
        assertThat((String) step.get("EXIT_MESSAGE")).contains("failedIds=" + failing + " (total=1)");
        assertThat(jdbc.queryForObject("SELECT STATUS FROM BATCH_JOB_EXECUTION WHERE JOB_EXECUTION_ID = ?", String.class,
                execution.getId())).isEqualTo("FAILED");

        tx.executeWithoutResult(s -> doCallRealMethod().when(recorder).record(any(), any(), eq(failing), any(), any()));
        assertThat(run().getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(fx.events(failing)).isEqualTo(1);
        assertThat(fx.events(first)).isEqualTo(1);
    }

    @Test
    void refusesWithoutStartOrWithFutureStartAndWritesNothing() {
        fx.legacy().create();
        long last = fx.lastSequence();
        Clock clock = Clock.fixed(BackfillFixture.T, ZoneOffset.UTC);
        SettlementBackfillTasklet missing = new SettlementBackfillTasklet(query, backfill,
                new SettlementBackfillProperties(true, null, 2), clock);
        SettlementBackfillTasklet future = new SettlementBackfillTasklet(query, backfill,
                new SettlementBackfillProperties(true, BackfillFixture.T.plusNanos(1000), 2), clock);

        StepContribution contribution = mock(StepContribution.class);
        assertThatThrownBy(() -> missing.execute(contribution, null)).hasMessage("MISSING_START");
        assertThatThrownBy(() -> future.execute(contribution, null)).hasMessage("START_IN_FUTURE");

        assertThat(logs()).containsExactly("settlement.backfill result=refused reason=MISSING_START",
                "settlement.backfill result=refused reason=START_IN_FUTURE");
        assertThat(fx.lastSequence()).isEqualTo(last);
    }

    @Test
    void isOffByDefault() {
        assertThat(context.getBeansOfType(SettlementBackfillRunner.class)).isEmpty();
        assertThat(new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withUserConfiguration(PropertiesOnly.class)
                .withPropertyValues("yeogi.batch.settlement-backfill.operation-started-at=2020-06-15T09:00:00"))
                .satisfies(runner -> runner.run(app -> assertThat(app).hasFailed())); // 시간대 없는 T는 기동 실패
        assertThatThrownBy(() -> new SettlementBackfillProperties(false, null, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @org.springframework.boot.context.properties.EnableConfigurationProperties(SettlementBackfillProperties.class)
    static class PropertiesOnly {
    }

    @Test
    void runnerReportsFailureWithoutThrowing() throws Exception {
        JobLauncher launcher = mock(JobLauncher.class);
        JobExecution failed = new JobExecution(1L);
        failed.setStatus(BatchStatus.FAILED);
        JobExecution completed = new JobExecution(2L);
        completed.setStatus(BatchStatus.COMPLETED);
        when(launcher.run(any(), any())).thenReturn(failed).thenReturn(completed)
                .thenThrow(new IllegalStateException("secret"));
        SettlementBackfillRunner runner = new SettlementBackfillRunner(launcher, job, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

        runner.run();
        runner.run();
        runner.run();

        assertThat(logs()).containsExactly("settlement.backfill result=job_failed status=FAILED",
                "settlement.backfill result=launch_failed error=IllegalStateException");
    }
}
