package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class OrchestrationStateMachineTest {

    @Test
    void illegalRunTransitionIsRejectedWithTypedError() {
        OrchestrationRun run = new OrchestrationRun("run-1");
        IllegalTransitionException ex = assertThrows(IllegalTransitionException.class, run::complete);
        assertEquals("run", ex.getEntity());
        assertEquals("PENDING", ex.getFrom());
        assertEquals("COMPLETED", ex.getTo());
        assertEquals(RunStatus.PENDING, run.getStatus());
    }

    @Test
    void terminalRunCannotTransitionAgain() {
        OrchestrationRun run = new OrchestrationRun("run-2");
        run.start();
        run.complete();
        assertThrows(IllegalTransitionException.class, () -> run.fail("late"));
        assertEquals(RunStatus.COMPLETED, run.getStatus());
    }

    @Test
    void illegalStageTransitionIsRejectedWithTypedError() {
        StageExecution stage = new StageExecution("stage-1", "build", 2);
        IllegalTransitionException ex = assertThrows(IllegalTransitionException.class, () ->
                stage.recordAttempt(new StageAttempt("a1", 1, AttemptOutcome.SUCCEEDED, null,
                        java.time.Instant.EPOCH)));
        assertEquals("stage", ex.getEntity());
        assertEquals(StageStatus.PENDING, stage.getStatus());
        assertTrue(stage.getAttempts().isEmpty());
    }
}
