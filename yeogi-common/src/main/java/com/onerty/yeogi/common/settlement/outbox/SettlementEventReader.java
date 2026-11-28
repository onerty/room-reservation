package com.onerty.yeogi.common.settlement.outbox;

import java.util.List;

/**
 * 정산 사건 조회(읽기 전용). 정산 서비스(U9)는 표를 직접 읽으므로, 이 조회는 Java 쪽 확인과 테스트에 씁니다.
 */
public interface SettlementEventReader {

    /** 한 번에 돌려주는 최대 건수(계약 1.1절의 소비 단위와 같음). */
    int MAX_LIMIT = 500;

    /**
     * {@code sequence > after}인 사건을 순번 오름차순으로 최대 {@code limit}건 돌려줍니다. 빈틈은 채우지 않습니다(BR4.2).
     *
     * @throws InvalidSettlementEventException after가 0 미만이거나 limit이 1~500 밖일 때
     */
    List<SettlementEvent> findAfter(long after, int limit);

    /**
     * 예약 또는 결제 한 건에 기록된 사건을 순번 오름차순으로 모두 돌려줍니다(BR4.3).
     *
     * @throws InvalidSettlementEventException aggregateType이 없거나 aggregateId가 1 미만일 때
     */
    List<SettlementEvent> findByAggregate(AggregateType aggregateType, long aggregateId);
}
