package com.onerty.yeogi.customer.reservation;

import com.onerty.yeogi.common.room.Reservation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    /**
     * 결제·취소용으로 예약 행 하나만 배타 잠급니다(U5 BR5.1, scalability-design 1절). 연관(결제·객실·재고)은 잠그지 않습니다.
     * 대기 시간은 호출한 쪽 트랜잭션의 {@code innodb_lock_wait_timeout}을 따릅니다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Reservation r WHERE r.id = :id")
    Optional<Reservation> findForUpdate(@Param("id") Long id);
}
