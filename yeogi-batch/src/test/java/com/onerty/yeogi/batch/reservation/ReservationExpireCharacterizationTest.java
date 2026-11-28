package com.onerty.yeogi.batch.reservation;

import com.onerty.yeogi.batch.room.RoomGenerationJobRunner;
import com.onerty.yeogi.common.room.Reservation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.batch.item.ItemReader;
import org.springframework.batch.item.ItemWriter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 미결제 만료 배치의 변경 전 특성 테스트(U6 NFR8.19, BR4.1). 지금 동작을 고정합니다.
 *
 * <p>지금 작업의 읽기 빈은 앱 기동 때 한 번 대상을 읽어 두므로, 시험이 넣은 예약은 작업을 다시 돌려도 읽지 않습니다. 그래서 정상 경로는
 * 작업의 읽기·처리·쓰기 빈 정의를 새로 불러 한 chunk처럼 트랜잭션 하나로 실행해 고정하고, 작업 실행은 따로 고정합니다.
 * U6에서 의도해서 바뀌는 동작은 "U6에서 바뀜"으로 표시하고, 이 커밋(변경 전)에서는 지금 값을 단정합니다. 실제 MySQL 격리 스키마가 필요합니다.</p>
 */
@SpringBootTest
class ReservationExpireCharacterizationTest {

    private static final AtomicLong RUN = new AtomicLong();

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;
    @MockitoBean private ReservationExpireJobRunner reservationExpireJobRunner;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private JobLauncher jobLauncher;
    @Autowired @Qualifier("reservationExpireJob") private Job reservationExpireJob;
    @Autowired private org.springframework.batch.core.repository.JobRepository jobRepository;
    @Autowired private org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Autowired private ReservationRepository reservationRepository;
    @Autowired private com.onerty.yeogi.batch.room.repository.RoomTypeStockRepository stockRepository;
    @Autowired private TransactionTemplate tx;

    private ExpiryFixture fx;

    @BeforeEach
    void setUp() {
        fx = ExpiryFixture.create(jdbc);
    }

    /** 지금 작업의 한 chunk를 새 읽기 빈으로 실행합니다(읽기 → 처리 → 쓰기, 트랜잭션 하나). */
    private void runOneChunk() throws Exception {
        // 설정 빈(프록시)의 메서드는 기동 때 만든 싱글턴을 돌려주므로, 설정 객체를 직접 만들어 새 읽기 빈을 얻습니다.
        ReservationExpireJobConfig config = new ReservationExpireJobConfig(jobRepository, transactionManager, reservationRepository,
                stockRepository);
        ItemReader<Reservation> reader = config.expiredReservationReader();
        ItemProcessor<Reservation, Reservation> processor = config.expiredReservationProcessor();
        ItemWriter<Reservation> writer = config.expiredReservationWriter();
        tx.executeWithoutResult(status -> {
            try {
                List<Reservation> items = new ArrayList<>();
                for (Reservation r = reader.read(); r != null; r = reader.read()) {
                    items.add(processor.process(r));
                }
                writer.write(new Chunk<>(items));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    @Test
    void expiresPendingReservationOlderThanFifteenMinutesAndReturnsStock() throws Exception {
        long old = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));

        runOneChunk();

        // 객실 해제, 재고 1→2. U6에서 바뀜: 지금은 cancel_type이 비고(-), 정산 사건이 없습니다(U6은 UNPAID_EXPIRED와 사건 2건).
        assertThat(fx.state(old)).isEqualTo("CANCELED|rooms=0|stock=2,2|-");
        assertThat(fx.events(old)).isZero();
    }

    @Test
    void keepsRecentPendingAndPaidReservations() throws Exception {
        long recent = fx.pending(ExpiryFixture.utcNowMinusMinutes(5));
        long paid = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));
        jdbc.update("UPDATE reservation SET status = 'RESERVED' WHERE id = ?", paid);

        runOneChunk();

        assertThat(fx.state(recent)).isEqualTo("PENDING|rooms=2|stock=1,1|-");
        assertThat(fx.state(paid)).isEqualTo("RESERVED|rooms=2|stock=1,1|-");
    }

    @Test
    void judgesByUpdatedAtNotCreatedAt() throws Exception {
        // 생성은 20분 전, 수정은 1분 전인 PENDING 예약
        long touched = fx.pending(ExpiryFixture.utcNowMinusMinutes(20), ExpiryFixture.utcNowMinusMinutes(1));

        runOneChunk();

        // U6에서 바뀜: 지금은 수정 시각 기준이라 남깁니다. U6은 생성 시각 기준(FR9.2)이라 만료합니다.
        assertThat(fx.state(touched)).isEqualTo("PENDING|rooms=2|stock=1,1|-");
    }

    @Test
    void jobRunAfterStartupDoesNotSeeNewTargets() throws Exception {
        long old = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));

        BatchStatus status = jobLauncher.run(reservationExpireJob, new JobParametersBuilder()
                .addLong("time", System.currentTimeMillis() + RUN.incrementAndGet()).toJobParameters()).getStatus();

        assertThat(status).isEqualTo(BatchStatus.COMPLETED);
        // U6에서 바뀜: 지금은 읽기 빈이 기동 때 한 번만 대상을 읽어, 기동 뒤 만료 대상이 된 예약을 처리하지 않습니다.
        // U6은 실행할 때마다 새로 조회합니다(FR9.2).
        assertThat(fx.state(old)).isEqualTo("PENDING|rooms=2|stock=1,1|-");
    }
}
