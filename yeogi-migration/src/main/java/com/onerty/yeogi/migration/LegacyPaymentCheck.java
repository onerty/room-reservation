package com.onerty.yeogi.migration;

import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * V7 적용 뒤 예약에 연결된 채 남은 PENDING 결제 수를 로그로 남깁니다(U5 BR4.2, NFR7.55 (8), 사람 결정 Q1).
 *
 * <p>PG 연동이 없어(AS7) PENDING의 실제 상태를 확인할 수 없으므로, U5는 그 예약의 결제를 막고(p0003) 건수만 알립니다.
 * 정리 방법은 사람이 정합니다. 0건이면 INFO, 1건 이상이면 WARN입니다. 이 확인이 실패해도 마이그레이션은 실패시키지 않습니다.</p>
 */
@Component
public class LegacyPaymentCheck implements Callback {

    private static final Logger log = LoggerFactory.getLogger(LegacyPaymentCheck.class);
    static final String QUERY = "SELECT COUNT(*) FROM payment WHERE status = 'PENDING' AND reservation_id IS NOT NULL";

    @Override
    public boolean supports(Event event, Context context) {
        return event == Event.AFTER_MIGRATE;
    }

    @Override
    public boolean canHandleInTransaction(Event event, Context context) {
        return true;
    }

    @Override
    public void handle(Event event, Context context) {
        check(context.getConnection());
    }

    @Override
    public String getCallbackName() {
        return "legacyPaymentCheck";
    }

    /** 건수를 세어 로그를 남기고 돌려줍니다. 셀 수 없으면 -1입니다(표가 아직 없거나 접속 오류). */
    static long check(Connection connection) {
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(QUERY)) {
            long count = rows.next() ? rows.getLong(1) : 0;
            if (count > 0) {
                log.warn("migration.legacy_pending_payments count={}", count);
            } else {
                log.info("migration.legacy_pending_payments count=0");
            }
            return count;
        } catch (SQLException | RuntimeException failure) {
            log.warn("migration.legacy_pending_payments check_failed={}", failure.getClass().getSimpleName());
            return -1;
        }
    }
}
