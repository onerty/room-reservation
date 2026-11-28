package com.onerty.yeogi.common.room.enums;

/** 결제 시도 결과(U5 entities.md). LEGACY_*는 V7이 기존 payment 행에서 복사한 이력입니다(사람 결정 Q1). */
public enum PaymentAttemptResult {
    SUCCEEDED,
    AMOUNT_MISMATCH,
    LEGACY_FAILED,
    LEGACY_PENDING
}
