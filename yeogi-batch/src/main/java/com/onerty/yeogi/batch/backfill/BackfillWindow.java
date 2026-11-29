package com.onerty.yeogi.batch.backfill;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;

/**
 * 운영 시작 시각 T와 거기서 계산한 값(U7 BR1.1, reliability-design 3절). 운영 시작 월은 T가 속한 KST 달입니다(U9와 같음).
 * 엔티티·질의의 {@code LocalDateTime}은 JVM 시간대 값이고 Hibernate가 UTC로 바꿉니다(U6과 같음).
 */
record BackfillWindow(Instant startedAt) {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    YearMonth month() {
        return YearMonth.from(startedAt.atZone(KST));
    }

    LocalDate firstDay() {
        return month().atDay(1);
    }

    LocalDateTime startedAtForEntities() {
        return LocalDateTime.ofInstant(startedAt, ZoneId.systemDefault());
    }

    static Instant instant(LocalDateTime entityTime) {
        return entityTime.atZone(ZoneId.systemDefault()).toInstant();
    }
}
