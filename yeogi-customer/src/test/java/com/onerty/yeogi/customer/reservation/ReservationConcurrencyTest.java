package com.onerty.yeogi.customer.reservation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 동시 예약(기준선 RS2·RS3, FR8.1, FR8.2, NFR8.6, NFR7.11). 준비된 스레드를 래치 하나로 동시에 출발시킵니다.
 * U4 변경 전 코드에서는 실패하는 것이 정상이며(결함 재현), 그 실행 기록은 code-summary.md에 있습니다.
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
}
