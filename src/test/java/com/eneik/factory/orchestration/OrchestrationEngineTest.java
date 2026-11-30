package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class OrchestrationEngineTest {

    @Test
    void stageThatFailsTwiceThenSucceedsContinuesAndRecordsBothAttempts() {
        OrchestrationEngine engine = new OrchestrationEngine();
        Stage stage = new Stage("build", 3);
        engine.addStage(stage);

        engine.run((name, attemptNumber) -> attemptNumber >= 3);

        assertEquals(RunStatus.COMPLETED, engine.getRunStatus());
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
        assertEquals(3, stage.getAttemptCount());
        assertEquals(2, stage.getAttempts().stream().filter(a -> !a.isSuccess()).count());
        assertEquals(1, stage.getAttempts().stream().filter(StageAttempt::isSuccess).count());
    }

    @Test
    void stageThatExhaustsRetryBudgetFailsRunWithStageAndAttemptCount() {
        OrchestrationEngine engine = new OrchestrationEngine();
        Stage stage = new Stage("deploy", 2);
        engine.addStage(stage);

        engine.run((name, attemptNumber) -> false);

        assertEquals(RunStatus.FAILED, engine.getRunStatus());
        assertEquals(StageStatus.FAILED, stage.getStatus());
        assertEquals(2, stage.getAttemptCount());
        String reason = engine.getFailureReason();
        assertNotNull(reason);
        assertTrue(reason.contains("deploy"), "reason must name the stage: " + reason);
        assertTrue(reason.contains("2"), "reason must name the attempt count: " + reason);
    }

    @Test
    void candidateSelectionFollowsEffectiveWeight() {
        WorkItem t1 = new WorkItem("a", WorkItem.Tier.T1, 1.0);
        WorkItem t2 = new WorkItem("b", WorkItem.Tier.T2, 2.5);
        WorkItem t3 = new WorkItem("c", WorkItem.Tier.T3, 5.0);

        WorkItem selected = OrchestrationEngine.selectNext(Arrays.asList(t1, t2, t3));

        assertNotNull(selected);
        assertEquals("c", selected.getId());
    }

    @Test
    void effectiveWeightClampsToTierBand() {
        assertEquals(1.5, WeightPolicy.effectiveWeight(new WorkItem("x", WorkItem.Tier.T1, 9.0)), 1e-9);
        assertEquals(5.0, WeightPolicy.effectiveWeight(new WorkItem("y", WorkItem.Tier.T3, 0.1)), 1e-9);
        assertEquals(4.0, WeightPolicy.effectiveWeight(new WorkItem("z", WorkItem.Tier.T2, 100.0)), 1e-9);
    }

    @Test
    void illegalTransitionIsRejectedAndNoStatePersisted() {
        OrchestrationEngine engine = new OrchestrationEngine();
        Stage stage = new Stage("test", 1);
        engine.addStage(stage);

        assertThrows(IllegalTransitionException.class,
                () -> engine.transitionStage(stage, StageStatus.SUCCEEDED));
        assertEquals(StageStatus.PENDING, stage.getStatus());
    }

    @Test
    void terminalStageCannotTransitionAgain() {
        OrchestrationEngine engine = new OrchestrationEngine();
        Stage stage = new Stage("test", 1);
        engine.addStage(stage);
        engine.transitionStage(stage, StageStatus.RUNNING);
        engine.transitionStage(stage, StageStatus.SUCCEEDED);

        assertThrows(IllegalTransitionException.class,
                () -> engine.transitionStage(stage, StageStatus.RUNNING));
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
    }

    @Test
    void selectNextReturnsNullForEmptyCandidates() {
        assertNull(OrchestrationEngine.selectNext(List.of()));
    }
}
