package com.onerty.yeogi.common.settlement.outbox;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.onerty.yeogi.common.settlement.outbox.OutboxTestSupport.uniqueAggregateId;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 동시 기록과 순번 빈틈(NFR7.2, BR2.2, 계약 1.1절). 실제 MySQL이 필요합니다.
 *
 * <p>트랜잭션 A가 기록한 뒤 커밋하지 않고 기다리는 동안, 트랜잭션 B가 기록하고 커밋합니다.
 * B는 A를 기다리지 않아야 하고, A보다 큰 순번이 먼저 커밋될 수 있습니다(늦은 커밋).
 */
@SpringBootTest
class SettlementEventConcurrencyTest {

    private static final Instant AT = Instant.parse("2026-11-30T15:00:00Z");

    @Autowired
    private SettlementEventRecorder recorder;

    @Autowired
    private SettlementEventReader reader;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void laterTransactionCommitsFirstWithoutWaitingAndBothSurvive() throws Exception {
        long idA = uniqueAggregateId();
        long idB = uniqueAggregateId();
        Outcome outcome = runOverlapping(idA, idB, false);

        assertThat(outcome.bMillis()).isLessThan(2_000);
        assertThat(outcome.bSequence()).isGreaterThan(outcome.aSequence());
        assertThat(reader.findByAggregate(AggregateType.PAYMENT, idA)).hasSize(1);
        assertThat(reader.findByAggregate(AggregateType.PAYMENT, idB)).hasSize(1);
    }

    @Test
    void rolledBackTransactionLeavesSequenceGap() throws Exception {
        long idA = uniqueAggregateId();
        long idB = uniqueAggregateId();
        Outcome outcome = runOverlapping(idA, idB, true);

        assertThat(reader.findByAggregate(AggregateType.PAYMENT, idA)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM settlement_event WHERE sequence = ?", Integer.class,
                outcome.aSequence())).isZero();
        assertThat(reader.findByAggregate(AggregateType.PAYMENT, idB)).singleElement()
                .extracting(SettlementEvent::sequence).isEqualTo(outcome.bSequence());
    }

    private record Outcome(long aSequence, long bSequence, long bMillis) {
    }

    private Outcome runOverlapping(long idA, long idB, boolean rollbackA) throws Exception {
        CountDownLatch aRecorded = new CountDownLatch(1);
        CountDownLatch bDone = new CountDownLatch(1);
        long[] aSequence = new long[1];

        CompletableFuture<Void> a = CompletableFuture.runAsync(() -> tx.executeWithoutResult(status -> {
            recorder.record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, idA, AT, Map.of("n", "a"));
            aSequence[0] = reader.findByAggregate(AggregateType.PAYMENT, idA).get(0).sequence();
            aRecorded.countDown();
            try {
                assertThat(bDone.await(10, TimeUnit.SECONDS)).isTrue();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            if (rollbackA) {
                status.setRollbackOnly();
            }
        }));

        assertThat(aRecorded.await(10, TimeUnit.SECONDS)).isTrue();
        long started = System.nanoTime();
        tx.executeWithoutResult(status -> recorder.record(
                SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, idB, AT, Map.of("n", "b")));
        long bMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        long bSequence = reader.findByAggregate(AggregateType.PAYMENT, idB).get(0).sequence();
        bDone.countDown();
        a.get(20, TimeUnit.SECONDS);
        return new Outcome(aSequence[0], bSequence, bMillis);
    }
}
