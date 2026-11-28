package com.onerty.yeogi.common.reservation;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.room.Reservation;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 재고 잠금·배정·반환(U4 BR4.3, BR5.1~BR5.3). 실제 MySQL 검증 스키마가 필요합니다. 행은 지우지 않습니다. */
@SpringBootTest
class ReservationInventoryIntegrationTest {

    @Autowired
    private ReservationInventory inventory;
    @Autowired
    private TransactionTemplate tx;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private JdbcTemplate jdbc;

    private long roomTypeId;
    private LocalDate night;

    @BeforeEach
    void setUp() {
        long hostId = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);
        jdbc.update("INSERT INTO host (host_id) VALUES (?)", hostId);
        jdbc.update("INSERT INTO accommodation (name, host_id) VALUES ('inv', ?)", hostId);
        long accommodationId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO room_type (name, capacity, price_per_night, accommodation_id) VALUES ('inv', 2, 1000, ?)",
                accommodationId);
        roomTypeId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        night = LocalDate.of(2032, 1, 1).plusDays(ThreadLocalRandom.current().nextInt(0, 10_000));
    }

    private String room(LocalDate date, String prefix) {
        String id = prefix + "-" + UUID.randomUUID();
        jdbc.update("INSERT INTO room (id, date, status, room_type_id) VALUES (?, ?, 'AVAILABLE', ?)", id, date, roomTypeId);
        return id;
    }

    private void stock(LocalDate date, int value) {
        jdbc.update("INSERT INTO room_type_stock (date, room_type_id, stock) VALUES (?, ?, ?)", date, roomTypeId, value);
    }

    private int stockOf(LocalDate date) {
        return jdbc.queryForObject("SELECT stock FROM room_type_stock WHERE room_type_id = ? AND date = ?", Integer.class,
                roomTypeId, date);
    }

    private long reservation(LocalDate checkIn, LocalDate checkOut) {
        jdbc.update("INSERT INTO reservation (guest_count, total_price, status, room_type_id, check_in, check_out) "
                + "VALUES (2, 1000, 'PENDING', ?, ?, ?)", roomTypeId, checkIn, checkOut);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private static void assertNoStock(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(YeogiException.class,
                e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.ROOM_STOCK_NOT_FOUND));
    }

    @Test
    void lockForReservationAcceptsStockAndRejectsMissingOrEmptyRows() {
        stock(night, 1);
        stock(night.plusDays(1), 0);
        tx.executeWithoutResult(s -> inventory.lockStocksForReservation(roomTypeId, List.of(night)));
        assertNoStock(() -> tx.executeWithoutResult(s -> inventory.lockStocksForReservation(roomTypeId,
                List.of(night.plusDays(1), night))));
        assertNoStock(() -> tx.executeWithoutResult(s -> inventory.lockStocksForReservation(roomTypeId,
                List.of(night, night.plusDays(2)))));
        assertThat(ReservationInventory.nights(night, night.plusDays(3))).containsExactly(night, night.plusDays(1),
                night.plusDays(2));
    }

    @Test
    void picksSmallestAvailableRoomAndAssignsItOnlyOnce() {
        stock(night, 2);
        String first = room(night, "a");
        room(night, "b");
        long reservationId = reservation(night, night.plusDays(1));

        String picked = tx.execute(s -> inventory.pickAvailableRoom(roomTypeId, night).orElseThrow());
        assertThat(picked).isEqualTo(first);
        tx.executeWithoutResult(s -> inventory.assignRoom(first, reservationId));
        assertNoStock(() -> tx.executeWithoutResult(s -> inventory.assignRoom(first, reservationId)));
        assertThat(jdbc.queryForObject("SELECT CONCAT(status, '|', reservation_id) FROM room WHERE id = ?", String.class, first))
                .isEqualTo("RESERVED|" + reservationId);
        Optional<String> next = tx.execute(s -> inventory.pickAvailableRoom(roomTypeId, night));
        assertThat(next).hasValueSatisfying(id -> assertThat(id).startsWith("b-"));
        Optional<String> none = tx.execute(s -> inventory.pickAvailableRoom(roomTypeId, night.plusDays(9)));
        assertThat(none).isEmpty();
    }

    @Test
    void decrementNeverGoesBelowZero() {
        stock(night, 1);
        tx.executeWithoutResult(s -> inventory.decrementStock(roomTypeId, night));
        assertNoStock(() -> tx.executeWithoutResult(s -> inventory.decrementStock(roomTypeId, night)));
        assertNoStock(() -> tx.executeWithoutResult(s -> inventory.decrementStock(roomTypeId, night.plusDays(1))));
        assertThat(stockOf(night)).isZero();
    }

    @Test
    void releaseReturnsOneStockPerNightAndFreesRooms() {
        stock(night, 0);
        stock(night.plusDays(1), 0);
        long reservationId = reservation(night, night.plusDays(2));
        String a = room(night, "a");
        String b = room(night.plusDays(1), "b");
        tx.executeWithoutResult(s -> {
            inventory.assignRoom(a, reservationId);
            inventory.assignRoom(b, reservationId);
        });

        tx.executeWithoutResult(s -> inventory.release(entityManager.find(Reservation.class, reservationId)));

        assertThat(stockOf(night)).isEqualTo(1);
        assertThat(stockOf(night.plusDays(1))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM room WHERE reservation_id = ?", Integer.class, reservationId)).isZero();
        assertThat(jdbc.queryForObject("SELECT GROUP_CONCAT(status) FROM room WHERE id IN (?, ?)", String.class, a, b))
                .isEqualTo("AVAILABLE,AVAILABLE");
    }

    @Test
    void releaseWithMissingStockRowFailsAndChangesNothing() {
        stock(night, 0);
        long reservationId = reservation(night, night.plusDays(2));

        assertThatThrownBy(() -> tx.executeWithoutResult(s -> inventory.release(entityManager.find(Reservation.class,
                reservationId)))).isInstanceOfSatisfying(YeogiException.class,
                e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.STOCK_NOT_FOUND));
        assertThat(stockOf(night)).isZero();
    }
}
