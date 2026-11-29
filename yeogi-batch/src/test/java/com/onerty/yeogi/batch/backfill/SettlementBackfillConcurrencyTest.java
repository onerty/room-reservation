package com.onerty.yeogi.batch.backfill;

import com.onerty.yeogi.batch.room.RoomGenerationJobRunner;
import com.onerty.yeogi.common.reservation.LockFailures;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventRecorder;
import com.zaxxer.hikari.HikariDataSource;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.onerty.yeogi.batch.backfill.BackfillFixture.AFTER_T;
import static com.onerty.yeogi.batch.backfill.BackfillFixture.PRICE;
import static com.onerty.yeogi.batch.backfill.BackfillFixture.WINDOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;

/**
 * 겹친 실행과 고객 취소(U7 NFR3.26, NFR3.27, NFR8.24, scalability-design 1·2절). 취소 API는 고객 앱에 있으므로 같은 SQL로 흉내 냅니다.
 * 실제 MySQL 격리 스키마가 필요합니다.
 */
@SpringBootTest(properties = "yeogi.batch.settlement-backfill.operation-started-at=" + BackfillFixture.STARTED_AT)
class SettlementBackfillConcurrencyTest {

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;
    @MockitoSpyBean private SettlementEventRecorder recorder;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ReservationBackfill backfill;
    @Autowired private HikariDataSource dataSource;
    @Autowired private TransactionTemplate tx;
    @Autowired private JobLauncher jobLauncher;
    @Autowired @Qualifier("settlementBackfillJob") private Job job;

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
    void twoRunsRecordOneEvent() throws Exception {
        long id = fx.legacy().create();
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<BackfillOutcome.Result>> calls = List.of(0, 1).stream().map(i -> CompletableFuture.supplyAsync(() -> {
            try {
                start.await();
            } catch (InterruptedException interrupted) {
                throw new IllegalStateException(interrupted);
            }
            return backfill.backfillOne(id, WINDOW).result();
        })).toList();
        start.countDown();
        assertThat(List.of(calls.get(0).get(20, TimeUnit.SECONDS), calls.get(1).get(20, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(BackfillOutcome.Result.RECORDED, BackfillOutcome.Result.ALREADY);
        assertThat(fx.events(id)).isEqualTo(1);
    }

    @Test
    void cancelFirstThenBackfillIsConfirmedWithoutRefund() throws Exception {
        long id = fx.legacy().create();
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            BackfillFixture.cancelLikeU5(connection, id, AFTER_T);
            CompletableFuture<BackfillOutcome.Result> waiting =
                    CompletableFuture.supplyAsync(() -> backfill.backfillOne(id, WINDOW).result());
            Thread.sleep(500);
            assertThat(waiting).isNotDone();
            connection.commit();
            assertThat(waiting.get(20, TimeUnit.SECONDS)).isEqualTo(BackfillOutcome.Result.RECORDED);
        }
        assertThat(fx.judged(id)).isEqualTo("CONFIRMED|[]");
        assertThat(fx.payload(id, "canceled") + fx.payload(id, "backfilledRefundAmount")).isEqualTo("false0");
        assertThat(fx.payload(id, "amount")).isEqualTo(String.valueOf(PRICE));
    }

    @Test
    void backfillFirstThenCancelNeedsReviewAndHoldsOnlyTheReservationRow() throws Exception {
        long id = fx.legacy().create();
        CountDownLatch recording = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        tx.executeWithoutResult(s -> doAnswer(invocation -> {
            recording.countDown();
            release.await(10, TimeUnit.SECONDS);
            return invocation.callRealMethod();
        }).when(recorder).record(any(), any(), eq(id), any(), any()));
        try {
            CompletableFuture<BackfillOutcome.Result> running =
                    CompletableFuture.supplyAsync(() -> backfill.backfillOne(id, WINDOW).result());
            assertThat(recording.await(10, TimeUnit.SECONDS)).isTrue();
            try (Connection connection = dataSource.getConnection()) {
                connection.setAutoCommit(false);
                // 예약 행만 잠겨 있으므로 결제·숙소·객실 유형 행은 바로 잡힙니다.
                try (Statement statement = connection.createStatement()) {
                    statement.executeQuery("SELECT id FROM payment WHERE id = " + fx.paymentId(id) + " FOR UPDATE NOWAIT").close();
                    statement.executeQuery("SELECT id FROM accommodation WHERE id = " + fx.accommodationId + " FOR UPDATE NOWAIT").close();
                    statement.executeQuery("SELECT id FROM room_type WHERE id = " + fx.roomTypeId + " FOR UPDATE NOWAIT").close();
                }
                connection.rollback();
                CompletableFuture<Void> cancel = CompletableFuture.runAsync(() -> {
                    try {
                        BackfillFixture.cancelLikeU5(connection, id, AFTER_T);
                        connection.commit();
                    } catch (java.sql.SQLException failure) {
                        throw new IllegalStateException(failure);
                    }
                });
                Thread.sleep(500);
                assertThat(cancel).isNotDone();
                release.countDown();
                assertThat(running.get(20, TimeUnit.SECONDS)).isEqualTo(BackfillOutcome.Result.RECORDED);
                cancel.get(20, TimeUnit.SECONDS);
            }
        } finally {
            release.countDown();
            tx.executeWithoutResult(s -> doCallRealMethod().when(recorder).record(any(), any(), eq(id), any(), any()));
        }
        assertThat(fx.judged(id)).isEqualTo("NEEDS_REVIEW|[\"CANCEL_UNCERTAIN\"]");
        assertThat(backfill.backfillOne(id, WINDOW).result()).isEqualTo(BackfillOutcome.Result.ALREADY);
        assertThat(fx.events(id)).isEqualTo(1);
    }

    @Test
    void lockedReservationFailsAloneAndLeavesNoSequenceGap() throws Exception {
        long locked = fx.legacy().create();
        long other = fx.legacy().create();
        long sequence = fx.probeSequence();
        JobExecution execution;
        long started = System.nanoTime();
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.executeQuery("SELECT id FROM reservation WHERE id = " + locked + " FOR UPDATE").close();
            }
            execution = jobLauncher.run(job, new JobParametersBuilder().addLong("test", System.nanoTime()).toJobParameters());
            connection.rollback();
        }
        assertThat((System.nanoTime() - started) / 1_000_000_000.0).isBetween(2.5, 10.0);
        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(List.of(fx.events(locked), fx.events(other))).containsExactly(0, 1);
        // 잠금 실패는 INSERT 전이라 순번을 쓰지 않습니다(NFR7.84).
        assertThat(fx.sequence(other)).isEqualTo(sequence + 1);
        assertThat(fx.probeSequence()).isEqualTo(sequence + 2);
    }

    @Test
    void lockFailureIsClassifiedForTheCaller() throws Exception {
        long id = fx.legacy().create();
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.executeQuery("SELECT id FROM reservation WHERE id = " + id + " FOR UPDATE").close();
            }
            RuntimeException failure = org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                    () -> backfill.backfillOne(id, WINDOW));
            assertThat(LockFailures.isLockFailure(failure)).isTrue();
            connection.rollback();
        }
        assertThat(backfill.backfillOne(id, WINDOW).result()).isEqualTo(BackfillOutcome.Result.RECORDED);
    }
}
