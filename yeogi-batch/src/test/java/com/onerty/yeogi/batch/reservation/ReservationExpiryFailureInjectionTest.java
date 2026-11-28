package com.onerty.yeogi.batch.reservation;

import com.onerty.yeogi.batch.room.RoomGenerationJobRunner;
import com.onerty.yeogi.common.reservation.ReservationExpiry;
import com.onerty.yeogi.common.reservation.ReservationInventory;
import com.onerty.yeogi.common.room.Reservation;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventRecorder;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

/**
 * 만료 한 건의 원자성과 건별 격리(U6 NFR7.63, NFR7.64, reliability-design 1절). 대역 설정은 U4·U5처럼 트랜잭션 안에서 합니다.
 * 실제 MySQL 격리 스키마가 필요합니다.
 */
@SpringBootTest
class ReservationExpiryFailureInjectionTest {

    private static final AtomicLong RUN = new AtomicLong();

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;
    @MockitoSpyBean private ReservationInventory inventory;
    @MockitoSpyBean private SettlementEventRecorder recorder;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ReservationExpiry expiry;
    @Autowired private TransactionTemplate tx;
    @Autowired private JobLauncher jobLauncher;
    @Autowired @Qualifier("reservationExpireJob") private Job job;

    private ExpiryFixture fx;

    @BeforeEach
    void setUp() {
        fx = ExpiryFixture.create(jdbc);
    }

    @org.junit.jupiter.api.AfterEach
    void tearDown() {
        fx.closeLeftovers();
    }

    private static LocalDateTime cutoff() {
        return ExpiryFixture.jvm(Instant.now().minus(Duration.ofMinutes(15)));
    }

    private static DataAccessResourceFailureException down() {
        return new DataAccessResourceFailureException("injected");
    }

    private void assertUnchanged(long id) {
        assertThat(fx.state(id)).isEqualTo("PENDING|rooms=2|stock=1,1|-");
        assertThat(fx.events(id)).isZero();
    }

    @Test
    void inventoryReleaseFailureRollsBackTheReservation() {
        long id = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));
        tx.executeWithoutResult(s -> doThrow(down()).when(inventory).release(any()));

        assertThatThrownBy(() -> expiry.expireOne(id, cutoff())).isInstanceOf(DataAccessResourceFailureException.class);
        assertUnchanged(id);
    }

    @Test
    void statusEventFailureRollsBackStockAndRooms() {
        long id = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));
        tx.executeWithoutResult(s -> doThrow(down()).when(recorder)
                .record(eq(SettlementEventType.RESERVATION_STATUS_CHANGED), any(), anyLong(), any(), any()));

        assertThatThrownBy(() -> expiry.expireOne(id, cutoff())).isInstanceOf(DataAccessResourceFailureException.class);
        assertUnchanged(id);
    }

    @Test
    void expiredEventFailureRollsBackEverythingAlreadyDone() {
        long id = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));
        // 상태 전이·재고 반환·상태 변경 사건이 이미 실행된 뒤 마지막 단계에서 실패시킵니다.
        tx.executeWithoutResult(s -> doThrow(down()).when(recorder)
                .record(eq(SettlementEventType.RESERVATION_EXPIRED), any(), anyLong(), any(), any()));

        assertThatThrownBy(() -> expiry.expireOne(id, cutoff())).isInstanceOf(DataAccessResourceFailureException.class);
        assertUnchanged(id);
    }

    @Test
    void oneFailureDoesNotRollBackOthersAndIsRetriedNextRun() throws Exception {
        long first = fx.pending(ExpiryFixture.utcNowMinusMinutes(30));
        long middle = fx.pending(ExpiryFixture.utcNowMinusMinutes(29));
        long last = fx.pending(ExpiryFixture.utcNowMinusMinutes(28));
        tx.executeWithoutResult(s -> doAnswer(invocation -> {
            if (((Reservation) invocation.getArgument(0)).getId() == middle) {
                throw down();
            }
            return invocation.callRealMethod();
        }).when(inventory).release(any()));

        JobExecution execution = jobLauncher.run(job, new JobParametersBuilder()
                .addLong("test", System.nanoTime() + RUN.incrementAndGet()).toJobParameters());

        assertThat(fx.state(first)).isEqualTo("CANCELED|rooms=0|stock=2,2|UNPAID_EXPIRED");
        assertThat(fx.state(last)).isEqualTo("CANCELED|rooms=0|stock=2,2|UNPAID_EXPIRED");
        assertUnchanged(middle);
        assertThat(execution.getStepExecutions().iterator().next().getExitStatus().getExitDescription())
                .contains(String.valueOf(middle));

        tx.executeWithoutResult(s -> doCallRealMethod().when(inventory).release(any()));
        jobLauncher.run(job, new JobParametersBuilder().addLong("test", System.nanoTime() + RUN.incrementAndGet()).toJobParameters());

        assertThat(fx.state(middle)).isEqualTo("CANCELED|rooms=0|stock=2,2|UNPAID_EXPIRED");
    }
}
