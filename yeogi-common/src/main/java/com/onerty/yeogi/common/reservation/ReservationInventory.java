package com.onerty.yeogi.common.reservation;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.room.Reservation;
import com.onerty.yeogi.common.room.RoomTypeDateId;
import com.onerty.yeogi.common.room.RoomTypeStock;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 날짜별 재고와 객실 배정(U4 BR4.3, BR5.1~BR5.3). 호출한 쪽 트랜잭션 안에서만 씁니다.
 *
 * <ul>
 *   <li>재고 행은 날짜 오름차순으로 한 건씩 배타 잠금합니다. 쓰는 쪽이 모두 같은 순서로 잠가 서로 교착하지 않습니다.</li>
 *   <li>재고 차감과 객실 배정은 조건부 UPDATE입니다. 바뀐 행이 없으면 거부해 음수 재고와 이중 배정을 남기지 않습니다.</li>
 *   <li>벌크 UPDATE를 쓰므로, 호출한 쪽은 같은 트랜잭션에서 그 재고·객실 엔티티를 다시 바꾸지 않습니다.</li>
 * </ul>
 */
@Component
public class ReservationInventory {

    @PersistenceContext
    private EntityManager entityManager;

    /** 숙박일 [checkIn, checkOut)의 날짜 목록입니다. */
    public static List<LocalDate> nights(LocalDate checkIn, LocalDate checkOut) {
        return checkIn.datesUntil(checkOut).toList();
    }

    /** 예약용 잠금: 재고 행을 날짜 순으로 잠그고, 행이 없거나 1 미만이면 거부합니다(BR5.1). */
    public void lockStocksForReservation(long roomTypeId, List<LocalDate> nights) {
        for (LocalDate night : nights.stream().sorted().toList()) {
            RoomTypeStock stock = lock(roomTypeId, night)
                    .orElseThrow(() -> new YeogiException(ErrorType.ROOM_STOCK_NOT_FOUND));
            if (stock.getStock() < 1) {
                throw new YeogiException(ErrorType.ROOM_STOCK_NOT_FOUND);
            }
        }
    }

    /** 그 날짜의 AVAILABLE이고 예약이 없는 객실 중 ID가 가장 작은 것(BR5.2). 잠그지 않는 조회입니다. */
    public Optional<String> pickAvailableRoom(long roomTypeId, LocalDate night) {
        List<String> ids = entityManager.createQuery("select r.id from Room r where r.roomType.id = :roomTypeId "
                        + "and r.date = :night and r.status = com.onerty.yeogi.common.room.enums.RoomStatus.AVAILABLE "
                        + "and r.reservation is null order by r.id", String.class)
                .setParameter("roomTypeId", roomTypeId)
                .setParameter("night", night)
                .setMaxResults(1)
                .getResultList();
        return ids.stream().findFirst();
    }

    /** 객실을 예약에 배정합니다. 이미 배정됐으면 거부합니다(BR5.3). */
    public void assignRoom(String roomId, long reservationId) {
        int updated = entityManager.createNativeQuery("UPDATE room SET status = 'RESERVED', reservation_id = :reservationId "
                        + "WHERE id = :roomId AND status = 'AVAILABLE' AND reservation_id IS NULL")
                .setParameter("reservationId", reservationId)
                .setParameter("roomId", roomId)
                .executeUpdate();
        if (updated != 1) {
            throw new YeogiException(ErrorType.ROOM_STOCK_NOT_FOUND);
        }
    }

    /** 재고를 1 뺍니다. 1 미만이면 거부합니다(BR5.3, FR8.2). */
    public void decrementStock(long roomTypeId, LocalDate night) {
        int updated = entityManager.createNativeQuery("UPDATE room_type_stock SET stock = stock - 1 "
                        + "WHERE room_type_id = :roomTypeId AND date = :night AND stock >= 1")
                .setParameter("roomTypeId", roomTypeId)
                .setParameter("night", night)
                .executeUpdate();
        if (updated != 1) {
            throw new YeogiException(ErrorType.ROOM_STOCK_NOT_FOUND);
        }
    }

    /** 취소 전이: 재고 행을 날짜 순으로 잠그고 숙박일마다 1씩 돌려준 뒤, 배정된 객실을 해제합니다(BR4.3). */
    public void release(Reservation reservation) {
        long roomTypeId = reservation.getRoomType().getId();
        for (LocalDate night : nights(reservation.getCheckIn(), reservation.getCheckOut())) {
            lock(roomTypeId, night).orElseThrow(() -> new YeogiException(ErrorType.STOCK_NOT_FOUND));
            entityManager.createNativeQuery("UPDATE room_type_stock SET stock = stock + 1 "
                            + "WHERE room_type_id = :roomTypeId AND date = :night")
                    .setParameter("roomTypeId", roomTypeId)
                    .setParameter("night", night)
                    .executeUpdate();
        }
        entityManager.createNativeQuery("UPDATE room SET status = 'AVAILABLE', reservation_id = NULL WHERE reservation_id = :id")
                .setParameter("id", reservation.getId())
                .executeUpdate();
    }

    private Optional<RoomTypeStock> lock(long roomTypeId, LocalDate night) {
        return Optional.ofNullable(entityManager.find(RoomTypeStock.class, new RoomTypeDateId(roomTypeId, night),
                LockModeType.PESSIMISTIC_WRITE));
    }
}
