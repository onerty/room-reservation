package com.onerty.yeogi.batch.backfill;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.batch.room.RoomGenerationJobRunner;
import com.onerty.yeogi.common.payment.PaymentRefundedPayload;
import com.onerty.yeogi.common.settlement.outbox.AggregateType;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventRecorder;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventType;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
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
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 초기 반영 끝단 간의 배치 쪽 생산자(U7 cicd-pipeline 2절, NFR7.88). `scripts/e2e/run-e2e.sh`의 2단계가 환경 변수를 주고 실행합니다.
 * 이전 데이터를 넣고 실제 작업을 실행한 뒤, 한 예약을 U5와 같은 행·사건으로 취소하고 작업을 다시 실행합니다. 결과는
 * {@code backfill.json}에 남기고 Python 시험이 읽습니다.
 */
@SpringBootTest(properties = "yeogi.batch.settlement-backfill.operation-started-at=${SETTLEMENT_BACKFILL_E2E_STARTED_AT}")
@EnabledIfEnvironmentVariable(named = "SETTLEMENT_BACKFILL_E2E_STARTED_AT", matches = ".+")
class SettlementBackfillE2eProducerTest {

    @MockitoBean private RoomGenerationJobRunner roomGenerationJobRunner;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private HikariDataSource dataSource;
    @Autowired private SettlementEventRecorder recorder;
    @Autowired private JobLauncher jobLauncher;
    @Autowired @Qualifier("settlementBackfillJob") private Job job;

    private BackfillFixture fx;

    @Test
    void recordsBackfillEventsForPython() throws Exception {
        Instant startedAt = Instant.parse(System.getenv("SETTLEMENT_BACKFILL_E2E_STARTED_AT"));
        BackfillWindow window = new BackfillWindow(startedAt);
        LocalDateTime paid = BackfillFixture.utc(startedAt.minus(2, ChronoUnit.DAYS));
        LocalDateTime beforeStart = BackfillFixture.utc(startedAt.minus(1, ChronoUnit.DAYS));
        LocalDate checkOut = window.firstDay().plusMonths(4).plusDays(9);
        fx = BackfillFixture.create(jdbc);

        Map<String, Long> ids = new LinkedHashMap<>();
        for (String name : new String[]{"notCanceled", "canceledBeforeU5", "canceledAfterBackfill", "unconfirmed"}) {
            ids.put(name, fx.legacy().paidAt(paid).checkOut(checkOut).create());
        }
        ids.put("unlinked", fx.legacy().paidAt(paid).checkOut(checkOut).roomType(null).create());
        ids.put("canceledBeforeStart", fx.canceled(beforeStart).paidAt(paid).checkOut(checkOut).create());
        ids.put("canceledAfterStart", fx.legacy().paidAt(paid).checkOut(checkOut).create());
        ids.put("beforeMonth", fx.legacy().paidAt(paid).checkOut(window.firstDay().minusDays(1)).create());
        ids.put("evented", fx.legacy().paidAt(paid).checkOut(checkOut).create());
        fx.paymentEventWithPayload(ids.get("evented"), fx.hostId, fx.accommodationId, checkOut, paid);
        cancelLikeU5(ids.get("canceledAfterStart"));

        JobExecution first = run();
        assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        int afterRun = events();
        assertThat(first.getStepExecutions().iterator().next().getWriteCount()).isEqualTo(afterRun);

        cancelLikeU5(ids.get("canceledAfterBackfill"));
        assertThat(run().getStatus()).isEqualTo(BatchStatus.COMPLETED);

        Map<String, Object> reservations = new LinkedHashMap<>();
        ids.forEach((name, id) -> reservations.put(name, Map.of("id", id, "paymentId", fx.paymentId(id), "amount", BackfillFixture.PRICE,
                "hostId", fx.hostId, "accommodationId", fx.accommodationId,
                "paidAt", paid.toInstant(java.time.ZoneOffset.UTC).toString(), "checkOut", checkOut.toString())));
        Map<String, Object> found = Map.of("startedAt", startedAt.toString(), "checkOutMonth", checkOut.withDayOfMonth(1).toString(),
                "reservations", reservations, "events", Map.of("afterRun", afterRun, "afterRerun", events()));
        Files.writeString(Path.of(System.getenv("SETTLEMENT_E2E_DIR"), "backfill.json"), new ObjectMapper().writeValueAsString(found));
    }

    private JobExecution run() throws Exception {
        return jobLauncher.run(job, new JobParametersBuilder().addLong("test", System.nanoTime()).toJobParameters());
    }

    private int events() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM settlement_event WHERE event_type = 'SETTLEMENT_BACKFILLED'", Integer.class);
    }

    /** 고객 취소: U5와 같은 행 변경 뒤 PaymentRefunded를 기록합니다. 취소 시각은 지금(T 이후)입니다. */
    private void cancelLikeU5(long reservationId) throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            BackfillFixture.cancelLikeU5(connection, reservationId, BackfillFixture.utc(now));
            connection.commit();
        }
        long paymentId = fx.paymentId(reservationId);
        long refundId = jdbc.queryForObject("SELECT MAX(id) FROM payment_cancel WHERE payment_id = ?", Long.class, paymentId);
        tx.executeWithoutResult(s -> recorder.record(SettlementEventType.PAYMENT_REFUNDED, AggregateType.PAYMENT, paymentId, now,
                new PaymentRefundedPayload(reservationId, paymentId, refundId, BackfillFixture.PRICE, now, "CUSTOMER_CANCEL")));
    }
}
