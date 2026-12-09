package com.onerty.yeogi.batch.backfill;

/** 확인 필요 사유(계약 1.2절). 사건 본문에는 상수 이름을 씁니다. */
enum BackfillIssue {
    MISSING_HOST_LINK,
    STATUS_MISMATCH,
    CANCEL_UNCERTAIN,
    AMOUNT_MISMATCH
}
