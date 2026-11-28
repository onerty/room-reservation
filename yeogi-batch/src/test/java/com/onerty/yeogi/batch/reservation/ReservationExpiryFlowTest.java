package com.onerty.yeogi.batch.reservation;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.batch.room.RoomGenerationJobRunner;
import com.onerty.yeogi.common.reservation.ExpiryOutcome;
import com.onerty.yeogi.common.reservation.ReservationExpiry;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 미결제 만료 한 건과 실행 한 번(U6 functional-spec 3.1·3.2, BR1.2·BR2·BR3). 실제 MySQL 격리 스키마가 필요합니다.
 * 시각은 UTC 원시 값으로 넣고, 기준 시각은 엔티티와 같은 JVM 시간대 값으로 넘깁니다(NFR7.65).
 */
@SpringBootTest
class ReservationExpiryFlowTest {

    private static final AtomicLong RUN = new AtomicLong();

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ReservationExpiry expiry;
    @Autowired private JobLauncher jobLauncher;
    @Autowired @Qualifier("reservationExpireJob") private Job job;
    @Autowired private HikariDataSource dataSource;

    private final ObjectMapper json = new ObjectMapper();
    private ExpiryFixture fx;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() {
        fx = ExpiryFixture.create(jdbc);
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(ReservationExpireTasklet.LOGGER_NAME)).addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        fx.closeLeftovers();
        ((Logger) LoggerFactory.getLogger(ReservationExpireTasklet.LOGGER_NAME)).detachAppender(logs);
    }

    private static LocalDateTime nowCutoff() {
        return ExpiryFixture.jvm(Instant.now().minus(Duration.ofMinutes(15)));
    }

    private JobExecution runJob() throws Exception {
        return jobLauncher.run(job, new JobParametersBuilder().addLong("test", System.nanoTime() + RUN.incrementAndGet())
                .toJobParameters());
    }

    private List<String> messages() {
        return logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    void expiresOneWithStatusAndExpiredEventsAtOneUtcInstant() throws Exception {
        long id = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));

        ExpiryOutcome outcome = expiry.expireOne(id, nowCutoff());

        assertThat(outcome).isEqualTo(new ExpiryOutcome(ExpiryOutcome.Result.EXPIRED, null));
        assertThat(fx.state(id)).isEqualTo("CANCELED|rooms=0|stock=2,2|UNPAID_EXPIRED");
        assertThat(fx.eventTypes(id)).isEqualTo("RESERVATION_STATUS_CHANGED:UNPAID_EXPIRED,RESERVATION_EXPIRED");
        var expired = jdbc.queryForMap("SELECT aggregate_type, aggregate_id, occurred_at, payload FROM settlement_event "
                + "WHERE event_type = 'RESERVATION_EXPIRED' AND aggregate_id = ?", id);
        assertThat(expired.get("aggregate_type")).isEqualTo("RESERVATION");
        JsonNode payload = json.readTree((String) expired.get("payload"));
        assertThat(payload.size()).isEqualTo(2);
        assertThat(payload.get("reservationId").asLong()).isEqualTo(id);
        assertThat(payload.get("cancelType").asText()).isEqualTo("UNPAID_EXPIRED");
        Instant occurred = ExpiryFixture.utc((LocalDateTime) expired.get("occurred_at"));
        assertThat(Duration.between(occurred, Instant.now()).abs()).isLessThan(Duration.ofMinutes(1)); // UTC로 저장(ADR-015)
        LocalDateTime updated = jdbc.queryForObject("SELECT updated_at FROM reservation WHERE id = ?", LocalDateTime.class, id);
        assertThat(Duration.between(occurred, ExpiryFixture.utc(updated)).abs()).isLessThan(Duration.ofSeconds(5));
    }

    /**
     * 15분 경계는 엄격히 이른 것만입니다(NFR7.65). 시험 JVM 시간대 그대로 확인합니다. 이 PC는 KST, CI(GitHub Actions)는 UTC라
     * 두 시간대가 모두 실행됩니다. 실행 중에 JVM 기본 시간대를 바꾸면 JDBC 연결이 연결 때 시간대를 붙잡아 날짜 변환이 어긋나므로 바꾸지 않습니다.
     */
    @Test
    void fifteenMinuteBoundaryIsStrict() {
        LocalDateTime created = ExpiryFixture.utcNowMinusMinutes(30).truncatedTo(ChronoUnit.MICROS);
        long id = fx.pending(created);
        Instant createdInstant = ExpiryFixture.utc(created);

        assertThat(expiry.expireOne(id, ExpiryFixture.jvm(createdInstant)).result()).isEqualTo(ExpiryOutcome.Result.NOT_DUE);
        assertThat(fx.state(id)).isEqualTo("PENDING|rooms=2|stock=1,1|-");
        assertThat(expiry.expireOne(id, ExpiryFixture.jvm(createdInstant.plus(1, ChronoUnit.MICROS))).result())
                .isEqualTo(ExpiryOutcome.Result.EXPIRED);
        System.out.println("[expiry] boundary checked in JVM zone " + java.time.ZoneId.systemDefault());
    }

    @Test
    void notPendingOrMissingReservationIsLeftAlone() {
        long paid = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));
        jdbc.update("UPDATE reservation SET status = 'RESERVED' WHERE id = ?", paid);

        assertThat(expiry.expireOne(paid, nowCutoff()).result()).isEqualTo(ExpiryOutcome.Result.NOT_PENDING);
        assertThat(expiry.expireOne(Long.MAX_VALUE, nowCutoff()).result()).isEqualTo(ExpiryOutcome.Result.NOT_PENDING);
        assertThat(fx.state(paid)).isEqualTo("RESERVED|rooms=2|stock=1,1|-");
        assertThat(fx.events(paid)).isZero();
    }

    @Test
    void legacyPendingPaymentIsKeptAndNoRefundIsRecorded() {
        long id = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));
        long payment = fx.payment(id, "PENDING");
        String before = jdbc.queryForObject("SELECT CONCAT(status, '|', amount, '|', reservation_id) FROM payment WHERE id = ?",
                String.class, payment);

        ExpiryOutcome outcome = expiry.expireOne(id, nowCutoff());

        // 사람 결정 Q1 A: 결제 행 그대로, 환불 기록 없음
        assertThat(outcome).isEqualTo(new ExpiryOutcome(ExpiryOutcome.Result.EXPIRED, payment));
        assertThat(jdbc.queryForObject("SELECT CONCAT(status, '|', amount, '|', reservation_id) FROM payment WHERE id = ?",
                String.class, payment)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_cancel WHERE payment_id = ?", Integer.class, payment)).isZero();
        assertThat(fx.state(id)).isEqualTo("CANCELED|rooms=0|stock=2,2|UNPAID_EXPIRED");
    }

    @Test
    void completedPaymentOnPendingReservationNeedsReviewAndChangesNothing() {
        long id = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));
        long payment = fx.payment(id, "COMPLETED");

        ExpiryOutcome outcome = expiry.expireOne(id, nowCutoff());

        assertThat(outcome).isEqualTo(new ExpiryOutcome(ExpiryOutcome.Result.NEEDS_REVIEW, payment));
        assertThat(fx.state(id)).isEqualTo("PENDING|rooms=2|stock=1,1|-");
        assertThat(fx.events(id)).isZero();
    }

    @Test
    void reservationWithoutAttributionSnapshotIsExpired() {
        long id = fx.pending(ExpiryFixture.utcNowMinusMinutes(20));
        jdbc.update("UPDATE reservation SET accommodation_id = NULL, host_id = NULL WHERE id = ?", id);

        assertThat(expiry.expireOne(id, nowCutoff()).result()).isEqualTo(ExpiryOutcome.Result.EXPIRED);
        assertThat(fx.state(id)).isEqualTo("CANCELED|rooms=0|stock=2,2|UNPAID_EXPIRED");
    }

    @Test
    void jobRecordsCountsFailedIdsAndLogsWithoutPersonalData() throws Exception {
        long ok = fx.pending(ExpiryFixture.utcNowMinusMinutes(40));
        long review = fx.pending(ExpiryFixture.utcNowMinusMinutes(39));
        fx.payment(review, "COMPLETED");
        long legacy = fx.pending(ExpiryFixture.utcNowMinusMinutes(38));
        long legacyPayment = fx.payment(legacy, "PENDING");
        long locked = fx.pending(ExpiryFixture.utcNowMinusMinutes(37));

        JobExecution execution;
        try (Connection holder = dataSource.getConnection()) {
            ExpiryFixture.hold(holder, "SELECT id FROM reservation WHERE id = " + locked + " FOR UPDATE");
            execution = runJob();
            holder.rollback();
        }

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED); // 건별 실패가 있어도 COMPLETED(기준선 BA1)
        StepExecution step = execution.getStepExecutions().iterator().next();
        assertThat(step.getReadCount()).isGreaterThanOrEqualTo(4);
        assertThat(step.getWriteCount()).isGreaterThanOrEqualTo(2);
        assertThat(step.getFilterCount()).isGreaterThanOrEqualTo(1);
        assertThat(step.getProcessSkipCount()).isGreaterThanOrEqualTo(1);
        assertThat(step.getExitStatus().getExitDescription()).contains("failedIds=").contains(String.valueOf(locked)).contains("total=");
        assertThat(fx.state(ok)).isEqualTo("CANCELED|rooms=0|stock=2,2|UNPAID_EXPIRED");
        assertThat(fx.state(locked)).isEqualTo("PENDING|rooms=2|stock=1,1|-");

        assertThat(messages()).contains("reservation.expire result=expired reservationId=" + ok,
                "reservation.expire result=expired reservationId=" + legacy + " legacyPendingPaymentId=" + legacyPayment,
                "reservation.expire result=failed reservationId=" + locked + " error=lock_timeout");
        assertThat(messages()).anyMatch(m -> m.startsWith("reservation.expire result=needs_review reservationId=" + review + " paymentId="));
        assertThat(messages()).anyMatch(m -> m.matches("reservation\\.expire result=run targets=\\d+ expired=\\d+ skipped=\\d+ "
                + "failed=\\d+ noCreatedAt=\\d+ elapsedMs=\\d+"));
        assertThat(messages()).noneMatch(m -> m.contains("100000") || m.contains("u6"));

        // 실패한 건은 다음 실행에서 만료됩니다(FR9.3).
        runJob();
        assertThat(fx.state(locked)).isEqualTo("CANCELED|rooms=0|stock=2,2|UNPAID_EXPIRED");
    }

    @Test
    void failedIdListIsTruncatedWithTotal() {
        List<Long> many = java.util.stream.LongStream.rangeClosed(1_000_000_000L, 1_000_000_500L).boxed().toList();

        String message = ReservationExpireTasklet.failedIds(many);

        assertThat(message).hasSizeLessThanOrEqualTo(ReservationExpireTasklet.EXIT_MESSAGE_LIMIT).contains(",...")
                .endsWith(" (total=501)");
        assertThat(ReservationExpireTasklet.failedIds(List.of(5L, 6L))).isEqualTo("failedIds=5,6 (total=2)");
    }
}
