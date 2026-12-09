package com.onerty.yeogi.batch.backfill;

import com.onerty.yeogi.common.room.enums.PaymentStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 초기 반영 대상 예약 ID의 키셋 조회(U7 BR1.2, scalability-design 3절). 잠그지 않고 ID만 읽습니다.
 * 결제 완료 사건이 있는 예약도 함께 읽고, 건별 처리에서 빼며 건수를 셉니다.
 */
@Component
public class BackfillTargetQuery {

    static final List<PaymentStatus> TARGET_STATUSES = List.of(PaymentStatus.COMPLETED, PaymentStatus.CANCELED);

    @PersistenceContext
    private EntityManager entityManager;

    /** {@code afterId} 다음 예약부터 {@code size}건. 첫 페이지는 0입니다. */
    List<Long> page(BackfillWindow window, long afterId, int size) {
        return entityManager.createQuery("SELECT r.id FROM Payment p JOIN p.reservation r WHERE p.status IN :statuses "
                        + "AND p.paidAt < :startedAt AND r.checkOut >= :firstDay AND r.id > :afterId ORDER BY r.id", Long.class)
                .setParameter("statuses", TARGET_STATUSES)
                .setParameter("startedAt", window.startedAtForEntities())
                .setParameter("firstDay", window.firstDay())
                .setParameter("afterId", afterId)
                .setMaxResults(size)
                .getResultList();
    }
}
