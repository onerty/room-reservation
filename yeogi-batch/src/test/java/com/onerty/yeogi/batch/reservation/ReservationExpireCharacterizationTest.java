package com.onerty.yeogi.batch.reservation;

import com.onerty.yeogi.batch.room.RoomGenerationJobRunner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 미결제 만료 배치의 특성 테스트(U6 NFR8.19, BR4.1).
 *
 * <p>변경 전 커밋(4ea83ac)에서는 작업의 읽기·처리·쓰기를 직접 불러 지금 동작을 고정했고 4건이 통과했습니다. 그때 읽기 빈은 기동 때
 * 한 번만 대상을 읽었습니다. 변경 뒤에는 실제 작업을 실행하고, "U6에서 바뀜"으로 표시한 단정만 새 동작으로 바꿨습니다.
 * 나머지(객실 해제, 재고 반환, 최근·결제된 예약은 남김)는 그대로입니다. 실제 MySQL 격리 스키마가 필요합니다.</p>
 */
@SpringBootTest
class ReservationExpireCharacterizationTest {

    private static final AtomicLong RUN = new AtomicLong();

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private JobLauncher jobLauncher;
    @Autowired @Qualifier("reservationExpireJob") private Job reservationExpireJob;

    private ExpiryFixture fx;

    @BeforeEach
    void setUp() {
        fx = ExpiryFixture.create(jdbc);
    }

    @org.junit.jupiter.api.AfterEach
    void tearDown() {
        fx.closeLeftovers();
    }

    private BatchStatus runJob() throws Exception {
        return jobLauncher.run(reservationExpireJob, new JobParametersBuilder()
                .addLong("time", System.currentTimeMillis() + RUN.incrementAndGet()).toJobParameters()).getStatus();
    }

    @Test
    void expiresPendingReservationOlderThanFifteenMinutesAndReturnsStock() throws Exception {
        long old = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));

        runJob();

        // 객실 해제, 재고 1→2. U6에서 바뀜: 변경 전에는 cancel_type이 비고(-) 사건이 없었습니다. 이제 UNPAID_EXPIRED와 사건 2건입니다.
        assertThat(fx.state(old)).isEqualTo("CANCELED|rooms=0|stock=2,2|UNPAID_EXPIRED");
        assertThat(fx.events(old)).isEqualTo(2);
    }

    @Test
    void keepsRecentPendingAndPaidReservations() throws Exception {
        long recent = fx.pending(ExpiryFixture.utcNowMinusMinutes(5));
        long paid = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));
        jdbc.update("UPDATE reservation SET status = 'RESERVED' WHERE id = ?", paid);

        runJob();

        assertThat(fx.state(recent)).isEqualTo("PENDING|rooms=2|stock=1,1|-");
        assertThat(fx.state(paid)).isEqualTo("RESERVED|rooms=2|stock=1,1|-");
    }

    @Test
    void judgesByCreatedAtNotUpdatedAt() throws Exception {
        long touched = fx.pending(ExpiryFixture.utcNowMinusMinutes(20), ExpiryFixture.utcNowMinusMinutes(1));

        runJob();

        // U6에서 바뀜: 변경 전에는 수정 시각 기준이라 남겼습니다. 이제 생성 시각 기준(FR9.2)이라 만료합니다.
        assertThat(fx.state(touched)).isEqualTo("CANCELED|rooms=0|stock=2,2|UNPAID_EXPIRED");
    }

    @Test
    void jobRunAfterStartupSeesNewTargets() throws Exception {
        long old = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));

        assertThat(runJob()).isEqualTo(BatchStatus.COMPLETED);

        // U6에서 바뀜: 변경 전에는 읽기 빈이 기동 때 한 번만 대상을 읽어 이 예약을 처리하지 않았습니다. 이제 실행마다 새로 조회합니다.
        assertThat(fx.state(old)).isEqualTo("CANCELED|rooms=0|stock=2,2|UNPAID_EXPIRED");
    }
}
