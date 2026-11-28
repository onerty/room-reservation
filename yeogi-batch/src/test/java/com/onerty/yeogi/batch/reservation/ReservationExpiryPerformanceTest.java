package com.onerty.yeogi.batch.reservation;

import com.onerty.yeogi.batch.room.RoomGenerationJobRunner;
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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 만료 대상 1,000건(각 2박) 한 번의 실행 시간(U6 NFR8.17). 목표 60초, 실패 조건 600초. 측정값을 출력합니다.
 * 실제 MySQL 격리 스키마가 필요합니다.
 */
@SpringBootTest
class ReservationExpiryPerformanceTest {

    static final int TARGETS = 1_000;

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private JobLauncher jobLauncher;
    @Autowired @Qualifier("reservationExpireJob") private Job job;

    @Test
    void thousandTargetsFinishWithinTheFailureLimit() throws Exception {
        ExpiryFixture fx = ExpiryFixture.create(jdbc);
        LocalDate in = LocalDate.of(2031, 1, 1);
        LocalDateTime created = ExpiryFixture.utcNowMinusMinutes(30);
        List<Object[]> stock = new ArrayList<>();
        stock.add(new Object[]{in, fx.roomTypeId, TARGETS * 2});
        stock.add(new Object[]{in.plusDays(1), fx.roomTypeId, TARGETS * 2});
        jdbc.batchUpdate("INSERT INTO room_type_stock (date, room_type_id, stock) VALUES (?, ?, ?)", stock);
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < TARGETS; i++) {
            jdbc.update("INSERT INTO reservation (check_in, check_out, guest_count, total_price, status, user_id, room_type_id, "
                            + "accommodation_id, host_id, created_at, updated_at, version) VALUES (?, ?, 2, 100000, 'PENDING', ?, ?, ?, ?, ?, ?, 0)",
                    in, in.plusDays(2), fx.userId, fx.roomTypeId, fx.accommodationId, fx.hostId, created, created);
            ids.add(jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class));
        }
        List<Object[]> rooms = new ArrayList<>();
        for (long id : ids) {
            rooms.add(new Object[]{UUID.randomUUID().toString(), in, fx.roomTypeId, id});
            rooms.add(new Object[]{UUID.randomUUID().toString(), in.plusDays(1), fx.roomTypeId, id});
        }
        jdbc.batchUpdate("INSERT INTO room (id, date, floor, room_number, status, room_type_id, reservation_id) "
                + "VALUES (?, ?, '1', '101', 'RESERVED', ?, ?)", rooms);

        long started = System.nanoTime();
        BatchStatus status = jobLauncher.run(job, new JobParametersBuilder().addLong("perf", System.nanoTime()).toJobParameters())
                .getStatus();
        long millis = (System.nanoTime() - started) / 1_000_000;
        System.out.println("[perf] expiry targets=" + TARGETS + " elapsed=" + millis + "ms (target 60000ms, limit 600000ms)");

        assertThat(status).isEqualTo(BatchStatus.COMPLETED);
        assertThat(millis).isLessThan(600_000L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reservation WHERE room_type_id = ? AND status = 'CANCELED' "
                + "AND cancel_type = 'UNPAID_EXPIRED'", Integer.class, fx.roomTypeId)).isEqualTo(TARGETS);
        assertThat(jdbc.queryForObject("SELECT GROUP_CONCAT(stock ORDER BY date) FROM room_type_stock WHERE room_type_id = ?",
                String.class, fx.roomTypeId)).isEqualTo((TARGETS * 3) + "," + (TARGETS * 3));
    }
}
