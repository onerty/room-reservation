package com.onerty.yeogi.common.settlement.outbox;

import java.util.concurrent.ThreadLocalRandom;

/**
 * 통합 테스트 공통 도우미. 표에는 삭제 경로가 없으므로(NFR7.3) 테스트는 행을 지우지 않고,
 * 실행마다 다른 큰 집합체 ID로 자기 행만 확인합니다. 남은 행은 검증 스키마와 함께 지워집니다.
 */
final class OutboxTestSupport {

    private OutboxTestSupport() {
    }

    static long uniqueAggregateId() {
        return ThreadLocalRandom.current().nextLong(1_000_000_000_000L, Long.MAX_VALUE / 2);
    }
}
