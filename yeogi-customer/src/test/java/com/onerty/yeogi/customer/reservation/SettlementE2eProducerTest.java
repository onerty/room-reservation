package com.onerty.yeogi.customer.reservation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.settlement.outbox.AggregateType;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventRecorder;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 끝단 간 워킹 스켈레톤의 Spring 쪽 생산자(U9 cicd-pipeline 2절 4단계). `scripts/e2e/run-e2e.sh`가 환경 변수
 * {@code SETTLEMENT_E2E_DIR}를 주고 띄울 때만 실행합니다. 일반 `./gradlew test`에서는 실행하지 않고, 실행 여부는 단계 3이
 * JUnit 결과로 확인합니다.
 *
 * <p>실제 Spring 트랜잭션으로 아웃박스에 씁니다.
 * <ul>
 *   <li>예약 API(고객 토큰) 세 번: U4가 {@code ReservationStatusChanged} 세 건을 커밋합니다.</li>
 *   <li>R1의 {@code PaymentCompleted}: U2 기록 기능. 실제 결제 API의 사건 기록은 U5가 만듭니다.</li>
 *   <li>롤백 순번: 기록 뒤 롤백해 자동 증가 순번 하나를 빈틈으로 남깁니다.</li>
 *   <li>늦은 커밋 쌍: X가 R2 결제를 기록하고 커밋하지 않은 채, Y가 R3 결제를 기록하고 먼저 커밋합니다. X는 Python 첫
 *   수집이 끝났다는 신호(`ingest1.done`)를 받은 뒤 커밋합니다.</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "SETTLEMENT_E2E_DIR", matches = ".+")
class SettlementE2eProducerTest {

    static final long SIGNAL_WAIT_SECONDS = 30;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TokenIssuer issuer;
    @Autowired
    private SettlementEventRecorder recorder;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private ObjectMapper objectMapper;

    private long sequenceOf(UUID eventId) {
        return jdbc.queryForObject("SELECT sequence FROM settlement_event WHERE event_id = ?", Long.class, eventId.toString());
    }

    private Map<String, Object> payment(ReservationTestFixture fx, long reservationId, long paymentId, LocalDate checkOut,
                                        Instant paidAt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("reservationId", reservationId);
        body.put("accommodationId", fx.accommodationId);
        body.put("hostId", fx.hostId);
        body.put("checkOutDate", checkOut.toString());
        body.put("paymentId", paymentId);
        body.put("amount", ReservationTestFixture.PRICE_PER_NIGHT);
        body.put("paidAt", paidAt.toString());
        return body;
    }

    private static boolean waitFor(Path file, long seconds) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (System.nanoTime() < deadline) {
            if (Files.exists(file)) {
                return true;
            }
            Thread.sleep(200);
        }
        return false;
    }

    @Test
    void producesOutboxEventsThroughRealSpringTransactions() throws Exception {
        Path dir = Path.of(System.getenv("SETTLEMENT_E2E_DIR"));
        Files.createDirectories(dir);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        ReservationTestFixture fx = ReservationTestFixture.create(jdbc);
        LocalDate checkIn = fx.baseDate;
        LocalDate checkOut = checkIn.plusDays(1);
        fx.open(checkIn, 3, 3);

        List<Long> reservations = new ArrayList<>();
        for (long user : new long[]{fx.userId, fx.newUser(), fx.newUser()}) {
            MvcResult result = mvc.perform(ReservationTestFixture.reservation(issuer, fx.body(user, checkIn, checkOut))).andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(200);
            reservations.add(objectMapper.readTree(result.getResponse().getContentAsString()).get("data").get("reservationId").asLong());
        }
        Instant paidAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        long[] payments = {9_000_000L + reservations.get(0), 9_000_000L + reservations.get(1), 9_000_000L + reservations.get(2)};

        UUID completed = tx.execute(status -> recorder.record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT,
                payments[0], Instant.now(), payment(fx, reservations.get(0), payments[0], checkOut, paidAt)));
        long completedSequence = sequenceOf(completed);

        AtomicLong rolledBack = new AtomicLong();
        tx.executeWithoutResult(status -> {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("reservationId", reservations.get(0));
            body.put("previousStatus", "PENDING");
            body.put("newStatus", "RESERVED");
            body.put("cause", "PAID");
            UUID id = recorder.record(SettlementEventType.RESERVATION_STATUS_CHANGED, AggregateType.RESERVATION,
                    reservations.get(0), Instant.now(), body);
            rolledBack.set(sequenceOf(id));
            status.setRollbackOnly();
        });

        CountDownLatch xRecorded = new CountDownLatch(1);
        AtomicReference<UUID> lateEvent = new AtomicReference<>();
        AtomicLong lateSequence = new AtomicLong();
        AtomicReference<Throwable> xFailure = new AtomicReference<>();
        Thread x = new Thread(() -> {
            try {
                tx.executeWithoutResult(status -> {
                    UUID id = recorder.record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, payments[1],
                            Instant.now(), payment(fx, reservations.get(1), payments[1], checkOut, paidAt));
                    lateEvent.set(id);
                    lateSequence.set(sequenceOf(id));
                    xRecorded.countDown();
                    try {
                        if (!waitFor(dir.resolve("ingest1.done"), SIGNAL_WAIT_SECONDS)) {
                            throw new IllegalStateException("ingest1.done was not signalled within " + SIGNAL_WAIT_SECONDS + "s");
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                });
            } catch (Throwable e) {
                xFailure.set(e);
                xRecorded.countDown();
            }
        }, "late-commit-x");
        x.start();
        assertThat(xRecorded.await(SIGNAL_WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        assertThat(xFailure.get()).isNull();
        UUID early = tx.execute(status -> recorder.record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT,
                payments[2], Instant.now(), payment(fx, reservations.get(2), payments[2], checkOut, paidAt)));
        long earlySequence = sequenceOf(early);
        assertThat(rolledBack.get()).isLessThan(lateSequence.get());
        assertThat(lateSequence.get()).isLessThan(earlySequence);

        Map<String, Object> fixture = new LinkedHashMap<>();
        fixture.put("reservations", reservations);
        fixture.put("payments", List.of(payments[0], payments[1], payments[2]));
        fixture.put("accommodationId", fx.accommodationId);
        fixture.put("hostId", fx.hostId);
        fixture.put("checkOutDate", checkOut.toString());
        fixture.put("amount", ReservationTestFixture.PRICE_PER_NIGHT);
        fixture.put("paidAt", paidAt.toString());
        fixture.put("completedEventId", completed.toString());
        fixture.put("completedSequence", completedSequence);
        fixture.put("rolledBackSequence", rolledBack.get());
        fixture.put("lateEventId", lateEvent.get().toString());
        fixture.put("lateSequence", lateSequence.get());
        fixture.put("earlyEventId", early.toString());
        fixture.put("earlySequence", earlySequence);
        Files.writeString(dir.resolve("fixture.json"), objectMapper.writeValueAsString(fixture));
        Files.writeString(dir.resolve("phase1.ready"), "ok");

        x.join(TimeUnit.SECONDS.toMillis(SIGNAL_WAIT_SECONDS + 5));
        assertThat(x.isAlive()).isFalse();
        assertThat(xFailure.get()).isNull();
        Files.writeString(dir.resolve("phase2.ready"), "ok");
    }
}
