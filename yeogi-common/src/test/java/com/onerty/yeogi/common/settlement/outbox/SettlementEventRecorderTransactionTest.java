package com.onerty.yeogi.common.settlement.outbox;

import com.onerty.yeogi.common.room.Payment;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;

import static com.onerty.yeogi.common.settlement.outbox.OutboxTestSupport.uniqueAggregateId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 호출한 쪽 트랜잭션 참여(NFR7.1, NFR7.6, NFR7.9, BR1.1, 이슈 #3 완료 조건). 실제 MySQL이 필요합니다. */
@SpringBootTest
class SettlementEventRecorderTransactionTest {

    private static final Instant AT = Instant.parse("2026-11-30T15:00:00Z");

    @Autowired
    private SettlementEventRecorder recorder;

    @Autowired
    private SettlementEventReader reader;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    private int countPayments(int amount) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM payment WHERE amount = ?", Integer.class, amount);
    }

    /** 다른 테스트와 겹치지 않는 결제 금액(이 테스트가 만든 payment 행만 세기 위함). */
    private static int uniqueAmount() {
        return (int) (uniqueAggregateId() % 1_000_000_000L) + 1;
    }

    @Test
    void recordWithoutTransactionFailsAndStoresNothing() {
        long id = uniqueAggregateId();
        assertThatThrownBy(() -> recorder.record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, id, AT,
                Map.of("paymentId", id)))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(reader.findByAggregate(AggregateType.PAYMENT, id)).isEmpty();
    }

    @Test
    void rollbackRemovesBothStateChangeAndEvent() {
        long id = uniqueAggregateId();
        int amount = uniqueAmount();
        tx.executeWithoutResult(status -> {
            entityManager.persist(Payment.builder().amount(amount).paidAt(LocalDateTime.now()).build());
            recorder.record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, id, AT, Map.of("amount", amount));
            status.setRollbackOnly();
        });
        assertThat(countPayments(amount)).isZero();
        assertThat(reader.findByAggregate(AggregateType.PAYMENT, id)).isEmpty();
    }

    @Test
    void commitKeepsBothStateChangeAndEvent() {
        long id = uniqueAggregateId();
        int amount = uniqueAmount();
        tx.executeWithoutResult(status -> {
            entityManager.persist(Payment.builder().amount(amount).paidAt(LocalDateTime.now()).build());
            recorder.record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, id, AT, Map.of("amount", amount));
        });
        assertThat(countPayments(amount)).isEqualTo(1);
        assertThat(reader.findByAggregate(AggregateType.PAYMENT, id)).hasSize(1);
    }

    @Test
    void caughtValidationFailureStillPreventsCommit() {
        int amount = uniqueAmount();
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            entityManager.persist(Payment.builder().amount(amount).paidAt(LocalDateTime.now()).build());
            try {
                recorder.record(SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, 0, AT, Map.of("amount", 1));
            } catch (InvalidSettlementEventException ignored) {
                // 호출한 쪽이 예외를 삼켜도 상태 변경만 커밋되면 안 됩니다.
            }
        })).isInstanceOf(UnexpectedRollbackException.class);
        assertThat(countPayments(amount)).isZero();
    }

    @Test
    void databaseErrorPropagatesToCallerWithoutPayloadValues() {
        long id = uniqueAggregateId();
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
        assertThatThrownBy(() -> readOnly.executeWithoutResult(status -> recorder.record(
                SettlementEventType.PAYMENT_COMPLETED, AggregateType.PAYMENT, id, AT, Map.of("cardSecret", "s3cr3t-777"))))
                .isInstanceOf(DataAccessException.class)
                .satisfies(error -> assertThat(error.getMessage()).doesNotContain("s3cr3t-777"));
        assertThat(reader.findByAggregate(AggregateType.PAYMENT, id)).isEmpty();
    }
}
