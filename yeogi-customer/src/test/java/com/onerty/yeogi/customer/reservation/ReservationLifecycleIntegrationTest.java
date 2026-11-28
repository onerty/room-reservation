package com.onerty.yeogi.customer.reservation;

import com.onerty.yeogi.common.reservation.IllegalReservationTransitionException;
import com.onerty.yeogi.common.reservation.ReservationLifecycle;
import com.onerty.yeogi.common.room.Reservation;
import com.onerty.yeogi.common.settlement.outbox.SettlementEventRecorder;
import com.onerty.yeogi.customer.reservation.dto.CreateReservationRequest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;

/**
 * 공통 상태 전이 기능(U4 BR2.1, BR4.1~BR4.3, NFR7.19~NFR7.22). U5·U6이 부를 기능을 실제 MySQL에서 확인합니다.
 * 실제 MySQL 검증 스키마와 Redis가 필요합니다.
 */
@SpringBootTest
class ReservationLifecycleIntegrationTest {

    @Autowired
    private ReservationService reservationService;
    @Autowired
    private ReservationLifecycle lifecycle;
    @Autowired
    private TransactionTemplate tx;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private JdbcTemplate jdbc;
    @MockitoSpyBean
    private SettlementEventRecorder recorder;

    private ReservationTestFixture fx;
    private LocalDate in;

    @BeforeEach
    void setUp() {
        fx = ReservationTestFixture.create(jdbc);
        in = fx.baseDate;
        fx.open(in, 2, 2);
        fx.open(in.plusDays(1), 2, 2);
    }

    private long reserve() {
        return reservationService.reserveRoom(new CreateReservationRequest(fx.userId, fx.roomTypeId, in, in.plusDays(2), 2))
                .reservationId();
    }

    private void inTx(long id, Consumer<Reservation> call) {
        tx.executeWithoutResult(status -> call.accept(entityManager.find(Reservation.class, id)));
    }

    private String row(long id) {
        return jdbc.queryForObject("SELECT CONCAT_WS('|', status, IFNULL(cancel_type, '-')) FROM reservation WHERE id = ?",
                String.class, id);
    }

    private List<String> events(long id) {
        return jdbc.queryForList("SELECT CONCAT_WS('|', IFNULL(JSON_UNQUOTE(JSON_EXTRACT(payload, '$.previousStatus')), 'null'), "
                + "JSON_UNQUOTE(JSON_EXTRACT(payload, '$.newStatus')), JSON_UNQUOTE(JSON_EXTRACT(payload, '$.cause'))) "
                + "FROM settlement_event WHERE event_type = 'RESERVATION_STATUS_CHANGED' AND aggregate_type = 'RESERVATION' "
                + "AND aggregate_id = ? ORDER BY sequence", String.class, id);
    }

    @Test
    void paidThenCustomerCancelReleasesRoomsAndReturnsStockOnce() {
        long id = reserve();
        inTx(id, lifecycle::markPaid);
        assertThat(row(id)).isEqualTo("RESERVED|-");
        inTx(id, lifecycle::cancelByCustomer);

        assertThat(row(id)).isEqualTo("CANCELED|CUSTOMER_CANCEL");
        assertThat(fx.linkedRooms(id)).isZero();
        assertThat(fx.stock(in)).isEqualTo(2);
        assertThat(fx.stock(in.plusDays(1))).isEqualTo(2);
        assertThat(events(id)).containsExactly("null|PENDING|CREATED", "PENDING|RESERVED|PAID",
                "RESERVED|CANCELED|CUSTOMER_CANCEL");

        assertThatThrownBy(() -> inTx(id, lifecycle::cancelByCustomer)).isInstanceOf(IllegalReservationTransitionException.class);
        assertThat(fx.stock(in)).isEqualTo(2);
        assertThat(events(id)).hasSize(3);
    }

    @Test
    void unpaidExpiryReleasesRoomsAndSetsCancelType() {
        long id = reserve();
        inTx(id, lifecycle::expireUnpaid);

        assertThat(row(id)).isEqualTo("CANCELED|UNPAID_EXPIRED");
        assertThat(fx.linkedRooms(id)).isZero();
        assertThat(fx.stock(in)).isEqualTo(2);
        assertThat(events(id)).containsExactly("null|PENDING|CREATED", "PENDING|CANCELED|UNPAID_EXPIRED");
        assertThatThrownBy(() -> inTx(id, lifecycle::markPaid)).isInstanceOf(IllegalReservationTransitionException.class);
    }

    @Test
    void releasedRoomsCanBeReservedAgain() {
        long first = reserve();
        long second = reserve();
        assertThat(fx.stock(in)).isZero();
        inTx(first, lifecycle::expireUnpaid);

        long third = reserve();

        assertThat(fx.linkedRooms(third)).isEqualTo(2);
        assertThat(fx.linkedRooms(second)).isEqualTo(2);
        assertThat(fx.stock(in)).isZero();
    }

    @Test
    void transitionWithoutTransactionIsRejected() {
        long id = reserve();
        Reservation detached = tx.execute(status -> entityManager.find(Reservation.class, id));
        assertThatThrownBy(() -> lifecycle.markPaid(detached)).isInstanceOf(IllegalTransactionStateException.class);
        assertThat(row(id)).isEqualTo("PENDING|-");
    }

    @Test
    void eventFailureRollsBackTheTransition() {
        long id = reserve();
        // 기록 기능은 트랜잭션 필수(MANDATORY) 프록시 뒤에 있어, 대역 설정도 트랜잭션 안에서 합니다.
        tx.executeWithoutResult(status -> doThrow(new DataAccessResourceFailureException("outbox down")).when(recorder)
                .record(any(), any(), anyLong(), any(), any()));

        assertThatThrownBy(() -> inTx(id, lifecycle::expireUnpaid)).isInstanceOf(DataAccessResourceFailureException.class);

        assertThat(row(id)).isEqualTo("PENDING|-");
        assertThat(fx.linkedRooms(id)).isEqualTo(2);
        assertThat(fx.stock(in)).isEqualTo(1);
        assertThat(events(id)).containsExactly("null|PENDING|CREATED");
    }
}
