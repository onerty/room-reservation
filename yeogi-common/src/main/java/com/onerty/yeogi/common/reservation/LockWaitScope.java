package com.onerty.yeogi.common.reservation;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 트랜잭션 하나에만 세션 잠금 대기 한도를 겁니다(U6 NFR8.18). U4 예약 생성·U5 결제와 같은 동작입니다.
 * JDBC 문장으로 직접 실행하고(JPA 네이티브 질의는 실행 전에 flush해 원래 예외를 가릴 수 있음), 복원에 실패하면 연결을 풀에서 뺍니다.
 * U4·U5 코드는 바꾸지 않고 U6만 씁니다.
 */
@Component
public class LockWaitScope {

    private static final Logger log = LoggerFactory.getLogger(LockWaitScope.class);

    private final DataSource dataSource;

    public LockWaitScope(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** 진행 중인 트랜잭션의 연결에 대기 한도(초)를 겁니다. */
    public void set(EntityManager entityManager, int seconds) {
        entityManager.unwrap(Session.class).doWork(connection -> execute(connection, Integer.toString(seconds)));
    }

    /** DEFAULT로 되돌립니다. 실패하면 연결을 풀에서 빼고, 원래 오류가 있으면 거기에 덧붙입니다. */
    public void restore(EntityManager entityManager, RuntimeException primary) {
        try {
            entityManager.unwrap(Session.class).doWork(connection -> {
                try {
                    execute(connection, "DEFAULT");
                } catch (SQLException restoreFailure) {
                    evict(connection);
                    throw restoreFailure;
                }
            });
        } catch (RuntimeException restoreFailure) {
            log.error("lock wait restore failed; connection evicted");
            if (primary != null) {
                primary.addSuppressed(restoreFailure);
            } else {
                throw restoreFailure;
            }
        }
    }

    private static void execute(Connection connection, String value) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET SESSION innodb_lock_wait_timeout = " + value);
        }
    }

    private void evict(Connection connection) {
        try {
            if (dataSource.isWrapperFor(HikariDataSource.class)) {
                dataSource.unwrap(HikariDataSource.class).evictConnection(connection);
            }
        } catch (SQLException | RuntimeException ignored) {
            // 풀에서 빼지 못해도 원래 오류를 우선합니다.
        }
    }
}
