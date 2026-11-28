package com.onerty.yeogi.batch.reservation;

import com.onerty.yeogi.common.room.enums.ReservationStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 만료 대상 키셋 조회(U6 BR1.2, scalability-design 3절). 잠그지 않고 ID와 정렬 키만 읽습니다.
 * 정렬 키는 생성 시각이고, 없으면 수정 시각입니다. (키, ID) 순서의 마지막 위치 다음부터 이어 읽으므로, 건너뛰거나 실패한 건이
 * 뒤 대상을 막지 않습니다. 시각은 엔티티와 같은 JVM 시간대 {@code LocalDateTime}입니다(Hibernate가 UTC로 바꿈).
 */
@Component
public class ExpiryTargetQuery {

    private static final String KEY = "COALESCE(r.createdAt, r.updatedAt)";

    @PersistenceContext
    private EntityManager entityManager;

    public record Target(long id, LocalDateTime key) {
    }

    /** {@code after}가 null이면 첫 페이지입니다. */
    public List<Target> page(LocalDateTime cutoff, Target after, int size) {
        String jpql = "SELECT r.id, " + KEY + " FROM Reservation r WHERE r.status = :pending AND " + KEY + " < :cutoff"
                + (after == null ? "" : " AND (" + KEY + " > :lastKey OR (" + KEY + " = :lastKey AND r.id > :lastId))")
                + " ORDER BY " + KEY + ", r.id";
        TypedQuery<Object[]> query = entityManager.createQuery(jpql, Object[].class)
                .setParameter("pending", ReservationStatus.PENDING)
                .setParameter("cutoff", cutoff)
                .setMaxResults(size);
        if (after != null) {
            query.setParameter("lastKey", after.key()).setParameter("lastId", after.id());
        }
        return query.getResultList().stream().map(row -> new Target((Long) row[0], (LocalDateTime) row[1])).toList();
    }

    /** 생성·수정 시각이 모두 없는 PENDING 예약 수(대상에서 빠짐, 요약 로그 noCreatedAt). */
    public long withoutTimestamps() {
        return entityManager.createQuery("SELECT COUNT(r) FROM Reservation r WHERE r.status = :pending "
                        + "AND r.createdAt IS NULL AND r.updatedAt IS NULL", Long.class)
                .setParameter("pending", ReservationStatus.PENDING).getSingleResult();
    }
}
