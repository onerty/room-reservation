package com.onerty.yeogi.common.reservation;

import jakarta.persistence.LockTimeoutException;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.PessimisticLockException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DeadlockLoserDataAccessException;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

/** 잠금 실패 판정(U4 BR5.4, security-design 3절). DB 없음. */
class LockFailuresTest {

    @Test
    void mysqlLockWaitTimeoutAndDeadlockCodesAreLockFailures() {
        assertThat(LockFailures.isLockFailure(new SQLException("wait", "HY000", 1205))).isTrue();
        assertThat(LockFailures.isLockFailure(new SQLException("deadlock", "40001", 1213))).isTrue();
        assertThat(LockFailures.isLockFailure(new SQLException("serialization", "40001", 0))).isTrue();
    }

    @Test
    void wrappedSqlExceptionsAreFoundInTheCauseChain() {
        PersistenceException wrapped = new PersistenceException("jpa",
                new RuntimeException("hibernate", new SQLException("deadlock", "40001", 1213)));
        assertThat(LockFailures.isLockFailure(wrapped)).isTrue();
    }

    @Test
    void springAndJpaLockExceptionsAreLockFailures() {
        assertThat(LockFailures.isLockFailure(new CannotAcquireLockException("timeout"))).isTrue();
        assertThat(LockFailures.isLockFailure(new DeadlockLoserDataAccessException("deadlock", null))).isTrue();
        assertThat(LockFailures.isLockFailure(new PessimisticLockException("lock"))).isTrue();
        assertThat(LockFailures.isLockFailure(new LockTimeoutException("lock"))).isTrue();
    }

    @Test
    void otherFailuresAreNotLockFailures() {
        assertThat(LockFailures.isLockFailure(new SQLException("duplicate", "23000", 1062))).isFalse();
        assertThat(LockFailures.isLockFailure(new DataIntegrityViolationException("fk"))).isFalse();
        assertThat(LockFailures.isLockFailure(new IllegalStateException("x"))).isFalse();
        assertThat(LockFailures.isLockFailure(null)).isFalse();
    }

    @Test
    void cyclicCauseChainTerminates() {
        RuntimeException first = new RuntimeException("first");
        RuntimeException second = new RuntimeException("second", first);
        first.initCause(second);
        assertThat(LockFailures.isLockFailure(first)).isFalse();
    }
}
