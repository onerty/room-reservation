package com.onerty.yeogi.batch.room;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

/**
 * 날짜별 객실 생성 Job이 쓰는 조회. 모두 List로 한 번에 읽고, Stream 쿼리는 쓰지 않습니다(#21).
 */
@Repository
class RoomGenerationQueries {

    private final EntityManager entityManager;

    RoomGenerationQueries(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /** 객실 유형별 실제 객실(ActualRoom) 수. 실제 객실이 없는 유형도 0으로 포함합니다. */
    List<RoomTypeRoomCount> actualRoomCounts() {
        return entityManager.createQuery("""
                SELECT new com.onerty.yeogi.batch.room.RoomGenerationQueries$RoomTypeRoomCount(rt.id, COUNT(ar.id))
                FROM RoomType rt LEFT JOIN ActualRoom ar ON ar.roomType = rt
                GROUP BY rt.id
                ORDER BY rt.id
                """, RoomTypeRoomCount.class).getResultList();
    }

    /** 기간 안에 이미 있는 날짜별 객실(Room) 수. */
    List<RoomDateCount> existingRoomCounts(LocalDate start, LocalDate end) {
        return entityManager.createQuery("""
                SELECT new com.onerty.yeogi.batch.room.RoomGenerationQueries$RoomDateCount(r.roomType.id, r.date, COUNT(r))
                FROM Room r
                WHERE r.date BETWEEN :start AND :end
                GROUP BY r.roomType.id, r.date
                """, RoomDateCount.class)
                .setParameter("start", start)
                .setParameter("end", end)
                .getResultList();
    }

    record RoomTypeRoomCount(Long roomTypeId, Long count) {
    }

    record RoomDateCount(Long roomTypeId, LocalDate date, Long count) {
    }
}
