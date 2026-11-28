package com.onerty.yeogi.customer.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.reservation.ReservationLifecycle;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventRecorder;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;

/**
 * 중간 저장 실패 시 전체 롤백(U5 BR1.5, BR2.3, 계약 C3 "사건 기록 실패 시 전체 롤백"). 결제 3곳·취소 3곳에서 예외를 내고,
 * 결제·시도·환불 기록·예약 상태·객실·재고·사건이 하나도 남지 않는지 봅니다. 대역 설정은 U4처럼 트랜잭션 안에서 합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PaymentFailureInjectionTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer issuer;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private TransactionTemplate tx;
    @MockitoSpyBean
    private SettlementEventRecorder recorder;
    @MockitoSpyBean
    private ReservationLifecycle lifecycle;
    @MockitoSpyBean
    private PaymentAttemptRepository attempts;
    @MockitoSpyBean
    private PaymentCancelRepository cancels;

    private PaymentTestSupport t;

    @BeforeEach
    void setUp() {
        t = new PaymentTestSupport(mvc, issuer, jdbc, objectMapper);
    }

    private static DataAccessResourceFailureException down() {
        return new DataAccessResourceFailureException("injected");
    }

    private void assertPaymentRolledBack(long id, MvcResult result) {
        assertThat(result.getResponse().getStatus()).isEqualTo(500);
        assertThat(t.state(id)).isEqualTo("PENDING|-|rooms=2|cancel=0");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempt WHERE reservation_id = ?", Integer.class, id)).isZero();
        assertThat(t.events(id)).isEqualTo(1);
    }

    private void assertCancelRolledBack(long id, int stockBefore, MvcResult result) {
        assertThat(result.getResponse().getStatus()).isEqualTo(500);
        assertThat(t.state(id)).isEqualTo("RESERVED|COMPLETED|rooms=2|cancel=0");
        assertThat(t.stockOf(id)).isEqualTo(stockBefore);
        assertThat(t.events(id)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT cancel_type FROM reservation WHERE id = ?", String.class, id)).isNull();
    }

    @Test
    void paymentAttemptSaveFailureRollsBackPayment() throws Exception {
        long id = t.reservation();
        tx.executeWithoutResult(s -> doThrow(down()).when(attempts).save(any()));

        assertPaymentRolledBack(id, t.pay(id, 100_000));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment WHERE amount = 100000 AND reservation_id = ?",
                Integer.class, id)).isZero();
    }

    @Test
    void statusTransitionFailureRollsBackPayment() throws Exception {
        long id = t.reservation();
        tx.executeWithoutResult(s -> doThrow(down()).when(lifecycle).markPaid(any()));

        assertPaymentRolledBack(id, t.pay(id, 100_000));
    }

    @Test
    void completedEventFailureRollsBackPaymentAndStatusEvent() throws Exception {
        long id = t.reservation();
        tx.executeWithoutResult(s -> doThrow(down()).when(recorder)
                .record(eq(SettlementEventType.PAYMENT_COMPLETED), any(), anyLong(), any(), any()));

        assertPaymentRolledBack(id, t.pay(id, 100_000));
    }

    @Test
    void refundRecordSaveFailureRollsBackCancel() throws Exception {
        long id = t.reservation();
        t.pay(id, 100_000);
        int stockBefore = t.stockOf(id);
        tx.executeWithoutResult(s -> doThrow(down()).when(cancels).save(any()));

        assertCancelRolledBack(id, stockBefore, t.cancel(id));
    }

    @Test
    void inventoryReleaseFailureRollsBackCancel() throws Exception {
        long id = t.reservation();
        t.pay(id, 100_000);
        int stockBefore = t.stockOf(id);
        tx.executeWithoutResult(s -> doThrow(down()).when(lifecycle).cancelByCustomer(any()));

        assertCancelRolledBack(id, stockBefore, t.cancel(id));
    }

    @Test
    void refundedEventFailureRollsBackRefundStockAndStatus() throws Exception {
        long id = t.reservation();
        t.pay(id, 100_000);
        int stockBefore = t.stockOf(id);
        // 상태 변경 사건과 재고 반환이 이미 실행된 뒤의 마지막 단계에서 실패시킵니다.
        tx.executeWithoutResult(s -> doThrow(down()).when(recorder)
                .record(eq(SettlementEventType.PAYMENT_REFUNDED), any(), anyLong(), any(), any()));

        assertCancelRolledBack(id, stockBefore, t.cancel(id));
    }
}
