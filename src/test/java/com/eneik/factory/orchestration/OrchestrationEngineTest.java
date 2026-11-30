package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class OrchestrationEngineTest {

    @Test
    void stageThatFailsTwiceThenSucceedsContinuesAndRecordsAllAttempts() {
        OrchestrationEngine engine = new OrchestrationEngine();
        engine.addStage("build", 3);

        assertEquals(StageStatus.PENDING, engine.recordAttempt("build", false, "flaky"));
        assertEquals(StageStatus.PENDING, engine.recordAttempt("build", false, "flaky"));
        assertEquals(StageStatus.SUCCEEDED, engine.recordAttempt("build", true, null));

        StageState state = engine.getStage("build");
        assertEquals(3, state.getAttemptCount());
        assertTrue(state.getAttempts().get(0).isSucceeded() == false);
        assertTrue(state.getAttempts().get(1).isSucceeded() == false);
        assertTrue(state.getAttempts().get(2).isSucceeded());
    }

    @Test
    void exhaustedRetryBudgetFailsWithReasonNamingStageAndAttemptCount() {
        OrchestrationEngine engine = new OrchestrationEngine();
        engine.addStage("deploy", 2);

        assertEquals(StageStatus.PENDING, engine.recordAttempt("deploy", false, "boom"));
        assertEquals(StageStatus.FAILED, engine.recordAttempt("deploy", false, "boom"));

        assertEquals("Stage 'deploy' failed after 2 attempts", engine.failureReason("deploy"));
    }

    @Test
    void illegalTransitionIsRejectedWithTypedErrorAndNoStatePersisted() {
        OrchestrationEngine engine = new OrchestrationEngine();
        engine.addStage("test", 1);
        engine.recordAttempt("test", true, null);

        StageStatus before = engine.getStage("test").getStatus();
        assertThrows(IllegalTransitionException.class,
                () -> engine.recordAttempt("test", false, "late"));
        assertEquals(before, engine.getStage("test").getStatus());
        assertEquals(1, engine.getStage("test").getAttemptCount());
    }

    @Test
    void candidateSelectionUsesSharedEffectiveWeight() {
        OrchestrationEngine engine = new OrchestrationEngine();
        List<Candidate> candidates = Arrays.asList(
                new Candidate("classic", EffectiveWeight.Tier.T1, 1.0),
                new Candidate("transitional", EffectiveWeight.Tier.T2, 1.0),
                new Candidate("modern", EffectiveWeight.Tier.T3, 1.0));

        assertEquals("modern", engine.selectNext(candidates).getId());
    }

    @Test
    void effectiveWeightRespectsTierCeilings() {
        assertEquals(8.0, EffectiveWeight.of(EffectiveWeight.Tier.T3, 100.0), 1e-9);
        assertEquals(4.0, EffectiveWeight.of(EffectiveWeight.Tier.T2, 100.0), 1e-9);
        assertEquals(1.5, EffectiveWeight.of(EffectiveWeight.Tier.T1, 100.0), 1e-9);
    }
}
