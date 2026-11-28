package com.onerty.yeogi.common.settlement.outbox;

/**
 * 사건 기록·조회 인자 검증 실패(BR1.2~BR1.4, BR4.2).
 *
 * <p>런타임 예외라 {@code MANDATORY} 경계를 지나면 호출한 쪽 트랜잭션이 rollback-only가 됩니다(NFR7.9).
 * 메시지에는 어느 항목이 왜 틀렸는지만 담고, 본문 값은 담지 않습니다(NFR7.6).
 */
public class InvalidSettlementEventException extends IllegalArgumentException {

    public InvalidSettlementEventException(String message) {
        super(message);
    }
}
