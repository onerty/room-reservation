package com.onerty.yeogi.common.settlement.outbox;

import java.time.Instant;
import java.util.UUID;

/**
 * 기록된 정산 사건 한 건(불변). 조회 결과로만 만들어집니다.
 *
 * @param sequence      DB가 발급한 순번. 커밋 순서와 다를 수 있고 빈틈이 있을 수 있습니다(BR2.2)
 * @param eventId       소비자 멱등 키(BR2.1)
 * @param eventType     사건 유형
 * @param schemaVersion 본문 스키마 버전
 * @param aggregateType 집합체 유형
 * @param aggregateId   예약 ID 또는 결제 ID
 * @param occurredAt    원천 상태가 바뀐 순간(UTC, 마이크로초 정밀도)
 * @param payloadJson   사건 유형별 본문 JSON 객체 문자열(봉투 필드 없음, BR3.1)
 */
public record SettlementEvent(
        long sequence,
        UUID eventId,
        SettlementEventType eventType,
        int schemaVersion,
        AggregateType aggregateType,
        long aggregateId,
        Instant occurredAt,
        String payloadJson
) {
}
