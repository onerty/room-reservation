package com.onerty.yeogi.batch.room;

import com.onerty.yeogi.batch.reservation.ReservationExpireJobRunner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * RoomGenerationJob2 전체 실행(#21). 검증용 스키마에서 실제 Job을 돌리고, 테스트가 만든 행은 끝나고 지웁니다.
 * 앱 기동 시 Job을 돌리는 두 러너는 목으로 바꿔 테스트에서만 Job을 실행합니다. 시각은 고정 Clock으로 정합니다.
 */
@SpringBootTest
class RoomGenerationJobTest {

    private static final long HOST_ID = 990021L;
    private static final AtomicLong RUN = new AtomicLong();

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;
    @MockitoBean private ReservationExpireJobRunner reservationExpireJobRunner;

    @Autowired private JobLauncher jobLauncher;
    @Autowired private Job roomGenerationJob;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MutableClock clock;

    private long twoRoomType;
    private long noRoomType;

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock();
        }
    }

    @BeforeEach
    void seed() {
        cleanUp();
        jdbc.update("INSERT INTO host (host_id, business_name, business_contact) VALUES (?, 'b21-host', '010')", HOST_ID);
        jdbc.update("INSERT INTO accommodation (location, name, host_id) VALUES ('seoul', 'b21-acc', ?)", HOST_ID);
        long accommodation = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        twoRoomType = insertRoomType(accommodation, "two-rooms");
        noRoomType = insertRoomType(accommodation, "no-rooms");
        for (String number : List.of("101", "102")) {
            jdbc.update("INSERT INTO actual_room (floor, room_number, room_type_id) VALUES ('1', ?, ?)", number, twoRoomType);
        }
    }

    @AfterEach
    void cleanUp() {
        String types = "SELECT rt.id FROM room_type rt JOIN accommodation a ON a.id = rt.accommodation_id WHERE a.host_id = " + HOST_ID;
        jdbc.update("DELETE FROM room WHERE room_type_id IN (" + types + ")");
        jdbc.update("DELETE FROM room_type_stock WHERE room_type_id IN (" + types + ")");
        jdbc.update("DELETE FROM actual_room WHERE room_type_id IN (" + types + ")");
        jdbc.update("DELETE rt FROM room_type rt JOIN accommodation a ON a.id = rt.accommodation_id WHERE a.host_id = ?", HOST_ID);
        jdbc.update("DELETE FROM accommodation WHERE host_id = ?", HOST_ID);
        jdbc.update("DELETE FROM host WHERE host_id = ?", HOST_ID);
    }

    @Test
    void generatesNextMonthRoomsAndStockPerActualRoom() throws Exception {
        clock.set("2026-11-15T03:00:00Z"); // KST 11-15 12:00

        assertThat(run().getStatus()).isEqualTo(BatchStatus.COMPLETED);

        assertThat(roomCountsByDate(twoRoomType)).hasSize(31).allSatisfy((date, count) -> {
            assertThat(date.getMonthValue()).isEqualTo(12);
            assertThat(count).isEqualTo(2L);
        });
        assertThat(roomCountsByDate(noRoomType)).isEmpty();
        assertThat(stockByDate(twoRoomType)).hasSize(31).containsEntry(LocalDate.of(2026, 12, 1), 2)
                .containsEntry(LocalDate.of(2026, 12, 31), 2);
        // 기존 동작 유지: 실제 객실이 없는 유형도 재고 0 행을 만듦
        assertThat(stockByDate(noRoomType)).hasSize(31).containsValue(0).doesNotContainValue(1);
    }

    @Test
    void lastMinuteOfMonthInKstStillTargetsNextMonth() throws Exception {
        clock.set("2026-11-30T14:59:00Z"); // KST 11-30 23:59

        run();

        assertThat(roomCountsByDate(twoRoomType).keySet())
                .allSatisfy(date -> assertThat(date).isBetween(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
    }

    @Test
    void kstMidnightAtYearEndTargetsJanuaryOfNextYear() throws Exception {
        clock.set("2026-11-30T15:30:00Z"); // UTC로는 11-30이지만 KST 12-01 00:30 → 대상은 2027-01

        run();

        Map<LocalDate, Long> rooms = roomCountsByDate(twoRoomType);
        assertThat(rooms).hasSize(31).containsKeys(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 31));
        assertThat(rooms.keySet()).allSatisfy(date -> assertThat(date.getYear()).isEqualTo(2027));
    }

    @Test
    void leapYearFebruaryHas29Days() throws Exception {
        clock.set("2028-01-10T00:00:00Z");

        run();

        assertThat(roomCountsByDate(twoRoomType)).hasSize(29).containsKey(LocalDate.of(2028, 2, 29));
        assertThat(stockByDate(twoRoomType)).hasSize(29);
    }

    @Test
    void rerunAndExistingRoomsDoNotCreateDuplicates() throws Exception {
        clock.set("2026-11-15T03:00:00Z");
        // 호스트 등록이 이미 만든 것처럼: 12-05에 객실 1개와 재고 행
        insertRoom(twoRoomType, LocalDate.of(2026, 12, 5));
        jdbc.update("INSERT INTO room_type_stock (date, room_type_id, stock) VALUES ('2026-12-05', ?, 7)", twoRoomType);

        run();
        run();

        Map<LocalDate, Long> rooms = roomCountsByDate(twoRoomType);
        assertThat(rooms).hasSize(31);
        assertThat(rooms.values()).containsOnly(2L);
        assertThat(stockByDate(twoRoomType)).hasSize(31).containsEntry(LocalDate.of(2026, 12, 5), 7);
    }

    @Test
    void secondRunInSameProcessUsesTheCurrentMonth() throws Exception {
        clock.set("2026-11-15T03:00:00Z");
        run();
        clock.set("2026-12-15T03:00:00Z");
        run();

        Map<LocalDate, Long> rooms = roomCountsByDate(twoRoomType);
        assertThat(rooms).hasSize(62).containsKeys(LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31));
        assertThat(stockByDate(twoRoomType)).hasSize(62);
    }

    @Test
    void completesWithoutRoomTypes() throws Exception {
        cleanUp();
        clock.set("2026-11-15T03:00:00Z");

        assertThat(run().getStatus()).isEqualTo(BatchStatus.COMPLETED);
    }

    private JobExecution run() throws Exception {
        return jobLauncher.run(roomGenerationJob, new JobParametersBuilder()
                .addLong("test-run", RUN.incrementAndGet())
                .addString("test-id", UUID.randomUUID().toString())
                .toJobParameters());
    }

    private long insertRoomType(long accommodation, String name) {
        jdbc.update("INSERT INTO room_type (capacity, description, name, price_per_night, accommodation_id) VALUES (2, 't', ?, 50000, ?)",
                name, accommodation);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private void insertRoom(long roomType, LocalDate date) {
        jdbc.update("INSERT INTO room (id, date, status, room_type_id) VALUES (?, ?, 'AVAILABLE', ?)",
                UUID.randomUUID().toString(), date, roomType);
    }

    private Map<LocalDate, Long> roomCountsByDate(long roomType) {
        Map<LocalDate, Long> result = new java.util.TreeMap<>();
        jdbc.query("SELECT date, COUNT(*) c FROM room WHERE room_type_id = ? GROUP BY date",
                rs -> { result.put(rs.getDate("date").toLocalDate(), rs.getLong("c")); }, roomType);
        return result;
    }

    private Map<LocalDate, Integer> stockByDate(long roomType) {
        Map<LocalDate, Integer> result = new java.util.TreeMap<>();
        jdbc.query("SELECT date, stock FROM room_type_stock WHERE room_type_id = ?",
                rs -> { result.put(rs.getDate("date").toLocalDate(), rs.getInt("stock")); }, roomType);
        return result;
    }

    /** 테스트마다 현재 시각을 바꿀 수 있는 Clock. */
    static class MutableClock extends Clock {
        private volatile Instant instant = Instant.parse("2026-11-15T03:00:00Z");
        private final ZoneId zone;

        MutableClock() { this(ZoneOffset.UTC); }
        private MutableClock(ZoneId zone) { this.zone = zone; }

        void set(String isoInstant) { instant = Instant.parse(isoInstant); }

        @Override public ZoneId getZone() { return zone; }
        @Override public Clock withZone(ZoneId zone) {
            MutableClock copy = new MutableClock(zone);
            copy.instant = this.instant;
            return copy;
        }
        @Override public Instant instant() { return instant; }
    }
}
