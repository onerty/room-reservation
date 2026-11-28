package com.onerty.yeogi.common.reservation;

import jakarta.persistence.LockTimeoutException;
import jakarta.persistence.PessimisticLockException;
import org.springframework.dao.PessimisticLockingFailureException;

import java.sql.SQLException;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * 잠금 대기 초과와 교착을 판정합니다(U4 BR5.4, security-design 3절).
 *
 * <p>{@code EntityManager}를 직접 쓰면 Spring Data의 예외 변환이 적용되지 않아, 같은 MySQL 오류가 JPA·Hibernate·Spring
 * 예외 중 어느 것으로든 올라올 수 있습니다. 그래서 예외 종류 하나가 아니라 원인 사슬 전체에서 판정합니다.
 */
public final class LockFailures {

    /** MySQL ER_LOCK_WAIT_TIMEOUT. */
    static final int LOCK_WAIT_TIMEOUT = 1205;
    /** MySQL ER_LOCK_DEADLOCK. */
    static final int DEADLOCK = 1213;
    /** SQL 표준 직렬화 실패(교착 포함). */
    static final String SERIALIZATION_FAILURE = "40001";

    private LockFailures() {
    }

    public static boolean isLockFailure(Throwable error) {
        Map<Throwable, Boolean> seen = new IdentityHashMap<>();
        for (Throwable cause = error; cause != null && seen.put(cause, true) == null; cause = cause.getCause()) {
            if (cause instanceof PessimisticLockingFailureException
                    || cause instanceof PessimisticLockException
                    || cause instanceof LockTimeoutException) {
                return true;
            }
            if (cause instanceof SQLException sql && (sql.getErrorCode() == LOCK_WAIT_TIMEOUT
                    || sql.getErrorCode() == DEADLOCK || SERIALIZATION_FAILURE.equals(sql.getSQLState()))) {
                return true;
            }
        }
        return false;
    }
}
