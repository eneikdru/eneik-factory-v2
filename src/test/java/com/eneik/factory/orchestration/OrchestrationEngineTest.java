package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class OrchestrationEngineTest {

    @Test
    void stageThatFailsTwiceThenSucceedsContinuesAndRecordsBothAttempts() {
        Stage stage = new Stage("build", 3);
        Run run = new Run("run-1", List.of(stage));
        AtomicInteger calls = new AtomicInteger();

        new OrchestrationEngine().execute(run, s -> calls.incrementAndGet() >= 3);

        assertEquals(RunStatus.COMPLETED, run.getStatus());
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
        assertEquals(3, stage.getAttemptCount());
        assertFalse(stage.getAttempts().get(0).isSucceeded());
        assertFalse(stage.getAttempts().get(1).isSucceeded());
        assertTrue(stage.getAttempts().get(2).isSucceeded());
    }

    @Test
    void exhaustedRetryBudgetFailsRunNamingStageAndAttemptCount() {
        Stage stage = new Stage("deploy", 2);
        Run run = new Run("run-2", List.of(stage));

        new OrchestrationEngine().execute(run, s -> false);

        assertEquals(RunStatus.FAILED, run.getStatus());
        assertEquals(StageStatus.FAILED, stage.getStatus());
        assertEquals(2, stage.getAttemptCount());
        assertTrue(run.getFailureReason().contains("deploy"));
        assertTrue(run.getFailureReason().contains("2"));
    }

    @Test
    void candidateSelectionFollowsSharedEffectiveWeight() {
        Candidate t1 = new Candidate("a", "T1", 0.5);
        Candidate t3 = new Candidate("b", "T3", 0.0);
        Candidate t2 = new Candidate("c", "T2", 0.0);

        Optional<Candidate> next = new OrchestrationEngine()
                .selectNext(Arrays.asList(t1, t2, t3));

        assertTrue(next.isPresent());
        assertEquals("b", next.get().getId());
        assertEquals(EffectiveWeight.of("T3", 0.0), next.get().effectiveWeight(), 1e-9);
    }

    @Test
    void illegalTransitionIsRejectedWithTypedErrorAndNoStatePersisted() {
        Run run = new Run("run-3", List.of(new Stage("s", 1)));

        IllegalTransitionException ex = assertThrows(IllegalTransitionException.class, run::complete);

        assertEquals("run:run-3", ex.getEntity());
        assertEquals(RunStatus.PENDING, run.getStatus());
    }

    @Test
    void effectiveWeightClampsToTierCeiling() {
        assertEquals(EffectiveWeight.T3_CEILING, EffectiveWeight.of("T3", 100.0), 1e-9);
        assertEquals(EffectiveWeight.T2_CEILING, EffectiveWeight.of("T2", 100.0), 1e-9);
        assertEquals(EffectiveWeight.T1_CEILING, EffectiveWeight.of("T1", 100.0), 1e-9);
    }
}
