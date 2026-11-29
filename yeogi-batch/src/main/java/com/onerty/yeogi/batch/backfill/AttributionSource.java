package com.onerty.yeogi.batch.backfill;

/** 귀속 값의 출처(U7 BR2). 실행 요약 로그에만 씁니다. */
enum AttributionSource {
    /** 예약 시점 스냅샷(U4) */
    SNAPSHOT,
    /** 예약 → 객실 유형 → 숙소 → 호스트 연결 */
    RESTORED,
    /** 호스트를 찾지 못함(MISSING_HOST_LINK) */
    UNATTRIBUTED
}
