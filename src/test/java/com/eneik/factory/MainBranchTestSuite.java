package com.eneik.factory;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.eneik.factory.orchestration.IllegalTransitionException;
import com.eneik.factory.orchestration.OrchestrationStateMachine;
import com.eneik.factory.orchestration.RunStatus;
import com.eneik.factory.orchestration.StageStatus;
import com.eneik.factory.v2.persistence.RunStore;
import com.eneik.factory.weight.EffectiveWeightCalculator;
import com.eneik.factory.weight.Tier;
import com.eneik.factory.weight.WeightValidationException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/**
 * Targeted falsification harness for core orchestration, weight, and persistence invariants.
 */
class MainBranchTestSuite {

    @Test
    void runStateMachineEnforcesExhaustiveTransitionMatrix() {
        Map<RunStatus, Set<RunStatus>> allowed = new EnumMap<>(RunStatus.class);
        allowed.put(RunStatus.PENDING, EnumSet.of(RunStatus.RUNNING));
        allowed.put(RunStatus.RUNNING, EnumSet.of(RunStatus.COMPLETED, RunStatus.FAILED));
        allowed.put(RunStatus.COMPLETED, EnumSet.noneOf(RunStatus.class));
        allowed.put(RunStatus.FAILED, EnumSet.noneOf(RunStatus.class));

        for (RunStatus from : RunStatus.values()) {
            Set<RunStatus> permitted = allowed.getOrDefault(from, EnumSet.noneOf(RunStatus.class));
            for (RunStatus to : RunStatus.values()) {
                if (permitted.contains(to)) {
                    assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(from, to));
                } else {
                    assertThrows(IllegalTransitionException.class,
                            () -> OrchestrationStateMachine.requireRunTransition(from, to),
                            () -> "Expected illegal run transition from " + from + " to " + to);
                }
            }
        }
    }

    @Test
    void stageStateMachineEnforcesExhaustiveTransitionMatrix() {
        Map<StageStatus, Set<StageStatus>> allowed = new EnumMap<>(StageStatus.class);
        allowed.put(StageStatus.PENDING, EnumSet.of(StageStatus.RUNNING));
        allowed.put(StageStatus.RUNNING, EnumSet.of(StageStatus.SUCCEEDED, StageStatus.FAILED));
        allowed.put(StageStatus.SUCCEEDED, EnumSet.noneOf(StageStatus.class));
        allowed.put(StageStatus.FAILED, EnumSet.noneOf(StageStatus.class));

        for (StageStatus from : StageStatus.values()) {
            Set<StageStatus> permitted = allowed.getOrDefault(from, EnumSet.noneOf(StageStatus.class));
            for (StageStatus to : StageStatus.values()) {
                if (permitted.contains(to)) {
                    assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(from, to));
                } else {
                    assertThrows(IllegalTransitionException.class,
                            () -> OrchestrationStateMachine.requireStageTransition(from, to),
                            () -> "Expected illegal stage transition from " + from + " to " + to);
                }
            }
        }
    }

    @Test
    void effectiveWeightCalculatorNeverExceedsTierCeilingAndIsDeterministic() {
        EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();
        double[] multipliers = {0.0d, 0.5d, 1.0d, 2.0d, 100.0d, 1e9d, Double.MAX_VALUE};

        for (Tier tier : Tier.values()) {
            assertTrue(tier.ceiling() >= tier.baseWeight(),
                    () -> "Ceiling must be >= baseWeight for tier " + tier);
            for (double multiplier : multipliers) {
                double first = calculator.compute(tier, multiplier);
                double second = calculator.compute(tier, multiplier);
                assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                        "Effective weight computation must be bit-identical");
                assertTrue(first <= tier.ceiling(),
                        () -> "Computed weight " + first + " exceeded ceiling " + tier.ceiling());
                assertTrue(first >= 0.0d, "Computed weight must be non-negative");
            }
        }
    }

    @Test
    void effectiveWeightCalculatorRejectsInvalidInputs() {
        EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();
        Tier anyTier = Tier.values()[0];

        assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0d));
        assertThrows(WeightValidationException.class, () -> calculator.compute(anyTier, null));
        assertThrows(WeightValidationException.class, () -> calculator.compute(anyTier, -0.0001d));
        assertThrows(WeightValidationException.class, () -> calculator.compute(anyTier, Double.NaN));
        assertThrows(WeightValidationException.class, () -> calculator.compute(anyTier, Double.POSITIVE_INFINITY));
        assertThrows(WeightValidationException.class, () -> calculator.compute(anyTier, Double.NEGATIVE_INFINITY));
    }

    @Test
    void runStoreTransitionStatusReturnsCasResultsWithoutReadThenSave() throws SQLException {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement updateStmt = mock(PreparedStatement.class);
        PreparedStatement existsStmt = mock(PreparedStatement.class);
        ResultSet existsRs = mock(ResultSet.class);

        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenReturn(updateStmt, existsStmt, updateStmt, existsStmt);
        when(existsStmt.executeQuery()).thenReturn(existsRs);

        RunStore store = new RunStore(dataSource);
        UUID runId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        Instant now = Instant.parse("2026-12-02T00:00:00Z");

        when(updateStmt.executeUpdate()).thenReturn(1);
        assertEquals(RunStore.CasResult.APPLIED,
                store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, now));

        when(updateStmt.executeUpdate()).thenReturn(0);
        when(existsRs.next()).thenReturn(true);
        assertEquals(RunStore.CasResult.CONFLICT,
                store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, now));

        when(updateStmt.executeUpdate()).thenReturn(0);
        when(existsRs.next()).thenReturn(false);
        assertEquals(RunStore.CasResult.NOT_FOUND,
                store.transitionStatus(runId, RunStore.RunStatus.PENDING, RunStore.RunStatus.RUNNING, now));
    }

    @Test
    void runStoreRecordTransitionRollsBackOnIdempotentReplay() throws SQLException {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement insertStmt = mock(PreparedStatement.class);

        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        when(connection.prepareStatement(anyString())).thenReturn(insertStmt);
        when(insertStmt.executeUpdate()).thenReturn(0);

        RunStore store = new RunStore(dataSource);
        boolean recorded = store.recordTransition(
                UUID.fromString("00000000-0000-0000-0000-000000000002"),
                "stage-1",
                1,
                RunStore.StageOutcome.SUCCEEDED,
                Duration.ofMillis(25),
                Instant.parse("2026-12-02T00:00:00Z"));

        assertFalse(recorded);
        verify(connection).rollback();
        verify(connection).setAutoCommit(true);
    }
}
