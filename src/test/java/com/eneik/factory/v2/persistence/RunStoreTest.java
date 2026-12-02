package com.eneik.factory.v2.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.eneik.factory.v2.persistence.RunStore.CasResult;
import com.eneik.factory.v2.persistence.RunStore.RunStatus;
import com.eneik.factory.v2.persistence.RunStore.StageOutcome;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

class RunStoreTest {

    private static final UUID RUN_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final Instant FIXED_NOW = Instant.parse("2026-12-02T12:00:00Z");

    @Test
    void transitionStatusReturnsAppliedWhenOneRowUpdated() throws SQLException {
        DataSource ds = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        PreparedStatement ps = mock(PreparedStatement.class);
        when(ds.getConnection()).thenReturn(conn);
        when(conn.prepareStatement(anyString())).thenReturn(ps);
        when(ps.executeUpdate()).thenReturn(1);

        RunStore store = new RunStore(ds);
        CasResult result = store.transitionStatus(RUN_ID, RunStatus.PENDING, RunStatus.RUNNING, FIXED_NOW);

        assertEquals(CasResult.APPLIED, result);
    }

    @Test
    void transitionStatusReturnsConflictWhenRowExistsWithDifferentStatus() throws SQLException {
        DataSource ds = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        PreparedStatement updatePs = mock(PreparedStatement.class);
        PreparedStatement existsPs = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);
        when(ds.getConnection()).thenReturn(conn);
        when(conn.prepareStatement(contains("UPDATE run SET status"))).thenReturn(updatePs);
        when(conn.prepareStatement(contains("SELECT 1 FROM run"))).thenReturn(existsPs);
        when(updatePs.executeUpdate()).thenReturn(0);
        when(existsPs.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(true);

        RunStore store = new RunStore(ds);
        CasResult result = store.transitionStatus(RUN_ID, RunStatus.PENDING, RunStatus.RUNNING, FIXED_NOW);

        assertEquals(CasResult.CONFLICT, result);
    }

    @Test
    void transitionStatusReturnsNotFoundWhenRowDoesNotExist() throws SQLException {
        DataSource ds = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        PreparedStatement updatePs = mock(PreparedStatement.class);
        PreparedStatement existsPs = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);
        when(ds.getConnection()).thenReturn(conn);
        when(conn.prepareStatement(contains("UPDATE run SET status"))).thenReturn(updatePs);
        when(conn.prepareStatement(contains("SELECT 1 FROM run"))).thenReturn(existsPs);
        when(updatePs.executeUpdate()).thenReturn(0);
        when(existsPs.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(false);

        RunStore store = new RunStore(ds);
        CasResult result = store.transitionStatus(RUN_ID, RunStatus.PENDING, RunStatus.RUNNING, FIXED_NOW);

        assertEquals(CasResult.NOT_FOUND, result);
    }

    @Test
    void markStalledReturnsAppliedWhenRunning() throws SQLException {
        DataSource ds = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        PreparedStatement ps = mock(PreparedStatement.class);
        when(ds.getConnection()).thenReturn(conn);
        when(conn.prepareStatement(anyString())).thenReturn(ps);
        when(ps.executeUpdate()).thenReturn(1);

        RunStore store = new RunStore(ds);
        assertEquals(CasResult.APPLIED, store.markStalled(RUN_ID, FIXED_NOW));
    }

    @Test
    void recordTransitionAdvancesLastSuccessStageAndCommitsOnSuccess() throws SQLException {
        DataSource ds = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        PreparedStatement insertPs = mock(PreparedStatement.class);
        PreparedStatement advancePs = mock(PreparedStatement.class);
        when(ds.getConnection()).thenReturn(conn);
        when(conn.getAutoCommit()).thenReturn(true);
        when(conn.prepareStatement(contains("INSERT INTO stage_transition"))).thenReturn(insertPs);
        when(conn.prepareStatement(contains("UPDATE run SET last_success_stage"))).thenReturn(advancePs);
        when(insertPs.executeUpdate()).thenReturn(1);
        when(advancePs.executeUpdate()).thenReturn(1);

        RunStore store = new RunStore(ds);
        boolean recorded = store.recordTransition(
                RUN_ID, "build", 1, StageOutcome.SUCCEEDED, Duration.ofMillis(250), FIXED_NOW);

        assertTrue(recorded);
        verify(conn).setAutoCommit(false);
        verify(advancePs).executeUpdate();
        verify(conn).commit();
        verify(conn).setAutoCommit(true);
    }

    @Test
    void recordTransitionRollsBackAndReturnsFalseOnDuplicateReplay() throws SQLException {
        DataSource ds = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        PreparedStatement insertPs = mock(PreparedStatement.class);
        when(ds.getConnection()).thenReturn(conn);
        when(conn.getAutoCommit()).thenReturn(true);
        when(conn.prepareStatement(contains("INSERT INTO stage_transition"))).thenReturn(insertPs);
        when(insertPs.executeUpdate()).thenReturn(0);

        RunStore store = new RunStore(ds);
        boolean recorded = store.recordTransition(
                RUN_ID, "build", 1, StageOutcome.SUCCEEDED, Duration.ofMillis(250), FIXED_NOW);

        assertFalse(recorded);
        verify(conn).rollback();
        verify(conn, never()).commit();
        verify(conn).setAutoCommit(true);
    }

    @Test
    void recordTransitionRollsBackWhenAdvanceFails() throws SQLException {
        DataSource ds = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        PreparedStatement insertPs = mock(PreparedStatement.class);
        PreparedStatement advancePs = mock(PreparedStatement.class);
        when(ds.getConnection()).thenReturn(conn);
        when(conn.getAutoCommit()).thenReturn(true);
        when(conn.prepareStatement(contains("INSERT INTO stage_transition"))).thenReturn(insertPs);
        when(conn.prepareStatement(contains("UPDATE run SET last_success_stage"))).thenReturn(advancePs);
        when(insertPs.executeUpdate()).thenReturn(1);
        when(advancePs.executeUpdate()).thenThrow(new SQLException("db failure"));

        RunStore store = new RunStore(ds);
        assertThrows(
                SQLException.class,
                () -> store.recordTransition(
                        RUN_ID, "build", 1, StageOutcome.SUCCEEDED, Duration.ofMillis(100), FIXED_NOW));
        verify(conn).rollback();
        verify(conn).setAutoCommit(true);
    }

    @Test
    void lastSuccessfulStageReturnsStageOrEmpty() throws SQLException {
        DataSource ds = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        PreparedStatement ps = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);
        when(ds.getConnection()).thenReturn(conn);
        when(conn.prepareStatement(anyString())).thenReturn(ps);
        when(ps.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(true, false);
        when(rs.getString(1)).thenReturn("test");

        RunStore store = new RunStore(ds);
        assertEquals(Optional.of("test"), store.lastSuccessfulStage(RUN_ID));
        assertEquals(Optional.empty(), store.lastSuccessfulStage(RUN_ID));
    }
}
