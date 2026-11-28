package com.onerty.yeogi.customer.reservation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 동시 예약(기준선 RS2·RS3, FR8.1, FR8.2, NFR8.6, NFR7.11). 준비된 스레드를 래치 하나로 동시에 출발시킵니다.
 * 처음 두 테스트는 U4 변경 전 코드에서 실패했습니다(결함 재현, 기록은 code-summary.md). 나머지는 변경 뒤 추가했습니다
 * (NFR7.16, NFR7.18, 기존 결제 취소와 겹침).
 * 실제 MySQL 검증 스키마가 필요합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReservationConcurrencyTest {

    static final int ROUNDS = 10;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private HikariDataSource dataSource;
    @Autowired
    private ObjectMapper objectMapper;

    private ReservationTestFixture fx;

    @BeforeEach
    void setUp() {
        fx = ReservationTestFixture.create(jdbc);
    }

    /** 요청 본문들을 동시에 보내고 HTTP 상태 코드를 돌려줍니다. */
    List<Integer> sendTogether(List<String> bodies) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(bodies.size());
        CountDownLatch ready = new CountDownLatch(bodies.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (String body : bodies) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return mvc.perform(post("/api/reservation").contentType(MediaType.APPLICATION_JSON).content(body))
                            .andReturn().getResponse().getStatus();
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(30, TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    private List<String> threeRequests(LocalDate in) {
        return List.of(fx.body(fx.userId, in, in.plusDays(1)), fx.body(fx.newUser(), in, in.plusDays(1)),
                fx.body(fx.userId, in, in.plusDays(1)));
    }

    @Test
    void threeConcurrentRequestsForTwoRoomsGiveTwoReservationsEveryRound() throws Exception {
        List<String> failures = new ArrayList<>();
        for (int round = 0; round < ROUNDS; round++) {
            LocalDate in = fx.baseDate.plusDays(round * 3L);
            fx.open(in, 2, 2);

            List<Integer> statuses = sendTogether(threeRequests(in));

            long ok = statuses.stream().filter(status -> status == 200).count();
            String observed = "round " + round + ": ok=" + ok + " statuses=" + statuses + " reservations=" + fx.reservations(in)
                    + " linkedRooms=" + fx.linkedRooms(in) + " stock=" + fx.stock(in);
            if (ok != 2 || fx.reservations(in) != 2 || fx.linkedRooms(in) != 2 || fx.stock(in) != 0
                    || statuses.stream().anyMatch(status -> status != 200 && (status < 400 || status >= 500))) {
                failures.add(observed);
            }
        }
        System.out.println("[rs2] failed rounds " + failures.size() + "/" + ROUNDS + " " + failures);
        assertThat(failures).isEmpty();
    }

    @Test
    void reservationAfterSellOutIsRejectedWithoutChanges() throws Exception {
        LocalDate in = fx.baseDate;
        fx.open(in, 2, 2);
        sendTogether(threeRequests(in));
        int reservationsBefore = fx.reservations(in);
        int stockBefore = fx.stock(in);

        int status = mvc.perform(post("/api/reservation").contentType(MediaType.APPLICATION_JSON)
                .content(fx.body(fx.newUser(), in, in.plusDays(1)))).andReturn().getResponse().getStatus();

        System.out.println("[rs3] status=" + status + " reservations=" + reservationsBefore + "->" + fx.reservations(in)
                + " stock=" + stockBefore + "->" + fx.stock(in) + " withoutRoom=" + fx.reservationsWithoutRoom(in));
        assertThat(status).isBetween(400, 499);
        assertThat(fx.reservations(in)).isEqualTo(2);
        assertThat(fx.stock(in)).isZero();
        assertThat(fx.reservationsWithoutRoom(in)).isZero();
    }

    @Test
    void tenConcurrentRequestsForStockTwoGiveTwoSuccessesAndNoServerError() throws Exception {
        LocalDate in = fx.baseDate;
        fx.open(in, 2, 2);
        fx.open(in.plusDays(1), 2, 2);
        List<String> bodies = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            bodies.add(fx.body(fx.newUser(), in, in.plusDays(2)));
        }

        long started = System.nanoTime();
        List<Integer> statuses = sendTogether(bodies);
        long millis = (System.nanoTime() - started) / 1_000_000;

        System.out.println("[concurrency] 10 requests " + statuses + " in " + millis + "ms");
        assertThat(statuses.stream().filter(status -> status == 200).count()).isEqualTo(2);
        assertThat(statuses).allMatch(status -> status == 200 || status == 404 || status == 409);
        assertThat(millis).isLessThan(10_000);
        assertThat(fx.stock(in)).isZero();
        assertThat(fx.stock(in.plusDays(1))).isZero();
        assertThat(fx.linkedRooms(in)).isEqualTo(2);
        assertThat(fx.reservationsWithoutRoom(in)).isZero();
    }

    @Test
    void otherDateIsNotBlockedByAHeldStockRow() throws Exception {
        LocalDate held = fx.baseDate;
        LocalDate free = held.plusDays(5);
        fx.open(held, 1, 1);
        fx.open(free, 1, 1);
        try (Connection holder = dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try (Statement statement = holder.createStatement()) {
                statement.executeQuery("SELECT stock FROM room_type_stock WHERE room_type_id = " + fx.roomTypeId
                        + " AND date = '" + held + "' FOR UPDATE").close();
            }
            long started = System.nanoTime();
            int status = mvc.perform(post("/api/reservation").contentType(MediaType.APPLICATION_JSON)
                    .content(fx.body(fx.userId, free, free.plusDays(1)))).andReturn().getResponse().getStatus();
            long millis = (System.nanoTime() - started) / 1_000_000;
            holder.rollback();

            System.out.println("[concurrency] other date while row held: " + status + " in " + millis + "ms");
            assertThat(status).isEqualTo(200);
            assertThat(millis).isLessThan(1_000);
        }
    }

    @Test
    void overlapWithLegacyCancelGivesNoServerErrorOrDoubleAssignment() throws Exception {
        LocalDate in = fx.baseDate;
        fx.open(in, 2, 2);
        List<Long> paid = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            String response = mvc.perform(post("/api/reservation").contentType(MediaType.APPLICATION_JSON)
                    .content(fx.body(fx.newUser(), in, in.plusDays(1)))).andReturn().getResponse().getContentAsString();
            long id = objectMapper.readTree(response).get("data").get("reservationId").asLong();
            mvc.perform(post("/api/payment").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reservationId\":" + id + ",\"amount\":" + ReservationTestFixture.PRICE_PER_NIGHT + "}"));
            paid.add(id);
        }

        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (long id : paid) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return mvc.perform(delete("/api/payment").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"reservationId\":" + id + "}")).andReturn().getResponse().getStatus();
                }));
                futures.add(pool.submit(() -> {
                    start.await();
                    return mvc.perform(post("/api/reservation").contentType(MediaType.APPLICATION_JSON)
                            .content(fx.body(fx.newUser(), in, in.plusDays(1)))).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(30, TimeUnit.SECONDS));
            }
            System.out.println("[concurrency] legacy cancel overlap " + statuses + " stock=" + fx.stock(in));
            assertThat(statuses).noneMatch(status -> status >= 500);
        } finally {
            pool.shutdownNow();
        }
        assertThat(fx.stock(in)).isGreaterThanOrEqualTo(0);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room WHERE room_type_id = ? AND date = ? AND reservation_id IS NOT NULL",
                Integer.class, fx.roomTypeId, in)).isLessThanOrEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT reservation_id FROM room WHERE room_type_id = ? AND date = ? "
                + "AND reservation_id IS NOT NULL GROUP BY reservation_id HAVING COUNT(*) > 1) d", Integer.class,
                fx.roomTypeId, in)).isZero();
    }
}
