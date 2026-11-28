package com.onerty.yeogi.common.settlement.outbox;

import java.time.Instant;
import java.util.UUID;

/**
 * 정산 사건 기록(계약 C3). 호출 단위(U4~U7)가 쓰는 유일한 쓰기 입구입니다.
 *
 * <ul>
 *   <li>호출한 쪽 트랜잭션 안에서만 기록합니다. 트랜잭션이 없으면 예외입니다(MANDATORY, BR1.1).</li>
 *   <li>호출한 쪽 트랜잭션이 롤백되면 사건도 남지 않습니다.</li>
 *   <li>{@code payload}는 계약 C2의 해당 메시지 본문(봉투 필드 제외)을 따르는 객체입니다(BR1.5, BR3.1).</li>
 * </ul>
 */
public interface SettlementEventRecorder {

    /**
     * 사건 한 건을 기록하고 사건 ID를 돌려줍니다.
     *
     * @throws InvalidSettlementEventException 인자가 규칙(BR1.2~BR1.4)에 맞지 않을 때
     * @throws org.springframework.transaction.IllegalTransactionStateException 진행 중인 트랜잭션이 없을 때
     * @throws org.springframework.dao.DataAccessException 저장에 실패했을 때(그대로 전파)
     */
    UUID record(SettlementEventType eventType, AggregateType aggregateType, long aggregateId,
                Instant occurredAt, Object payload);
}
