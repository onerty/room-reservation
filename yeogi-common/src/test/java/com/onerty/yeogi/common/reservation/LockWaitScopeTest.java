package com.onerty.yeogi.common.reservation;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.hibernate.jdbc.Work;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 잠금 대기 설정·복원과 복원 실패 시 연결 제거(U6 NFR8.18). DB 없이 대역으로 확인합니다. */
class LockWaitScopeTest {

    private final HikariDataSource dataSource = mock(HikariDataSource.class);
    private final EntityManager entityManager = mock(EntityManager.class);
    private final Session session = mock(Session.class);
    private final Connection connection = mock(Connection.class);
    private final Statement statement = mock(Statement.class);
    private final LockWaitScope scope = new LockWaitScope(dataSource);

    private void wire() throws SQLException {
        when(entityManager.unwrap(Session.class)).thenReturn(session);
        doAnswer(invocation -> {
            ((Work) invocation.getArgument(0)).execute(connection);
            return null;
        }).when(session).doWork(any());
        when(connection.createStatement()).thenReturn(statement);
        when(dataSource.isWrapperFor(HikariDataSource.class)).thenReturn(true);
        when(dataSource.unwrap(HikariDataSource.class)).thenReturn(dataSource);
    }

    /** Hibernate처럼 Work 안의 SQLException을 런타임 예외로 감쌉니다. */
    private void failingStatement() throws SQLException {
        when(statement.execute(anyString())).thenThrow(new SQLException("down"));
        doAnswer(invocation -> {
            try {
                ((Work) invocation.getArgument(0)).execute(connection);
            } catch (SQLException e) {
                throw new IllegalStateException(e);
            }
            return null;
        }).when(session).doWork(any());
    }

    @Test
    void setsAndRestoresTheSessionWait() throws Exception {
        wire();

        scope.set(entityManager, 3);
        scope.restore(entityManager, null);

        verify(statement).execute("SET SESSION innodb_lock_wait_timeout = 3");
        verify(statement).execute("SET SESSION innodb_lock_wait_timeout = DEFAULT");
    }

    @Test
    void restoreFailureEvictsConnectionAndIsAddedToPrimary() throws Exception {
        wire();
        failingStatement();
        RuntimeException primary = new RuntimeException("primary");

        scope.restore(entityManager, primary);

        verify(dataSource).evictConnection(connection);
        assertThat(primary.getSuppressed()).hasSize(1);
    }

    @Test
    void restoreFailureWithoutPrimaryIsThrown() throws Exception {
        wire();
        failingStatement();

        assertThatThrownBy(() -> scope.restore(entityManager, null)).isInstanceOf(IllegalStateException.class);
        verify(dataSource).evictConnection(connection);
    }

    @Test
    void evictionFailureDoesNotHideTheRestoreError() throws Exception {
        wire();
        failingStatement();
        when(dataSource.isWrapperFor(HikariDataSource.class)).thenThrow(new SQLException("no pool"));

        assertThatThrownBy(() -> scope.restore(entityManager, null)).isInstanceOf(IllegalStateException.class);
    }
}
