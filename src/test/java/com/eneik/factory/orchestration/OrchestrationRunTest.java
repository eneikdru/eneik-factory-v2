package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class OrchestrationRunTest {

    @Test
    void runFailsWithStageNameAndAttemptCountWhenBudgetExhausted() {
        StageExecution stage = new StageExecution("compile", new RetryPolicy(2));
        OrchestrationRun run = new OrchestrationRun("run-1", List.of(stage));
        run.advance(RunState.RUNNING);

        run.recordStageAttempt(0, false, "boom-1");
        run.recordStageAttempt(0, false, "boom-2");

        assertEquals(RunState.FAILED, run.getState());
        assertTrue(run.getFailureReason().contains("compile"));
        assertTrue(run.getFailureReason().contains("2 attempt"));
    }

    @Test
    void illegalTransitionIsRejectedAndStateIsNotPersisted() {
        StageExecution stage = new StageExecution("compile", new RetryPolicy(1));
        OrchestrationRun run = new OrchestrationRun("run-2", List.of(stage));

        IllegalTransitionException ex = assertThrows(IllegalTransitionException.class,
                () -> run.advance(RunState.COMPLETED));
        assertEquals("PENDING", ex.getFrom());
        assertEquals("COMPLETED", ex.getTo());
        assertEquals(RunState.PENDING, run.getState());
    }

    @Test
    void terminalRunRejectsFurtherTransitions() {
        StageExecution stage = new StageExecution("compile", new RetryPolicy(1));
        OrchestrationRun run = new OrchestrationRun("run-3", List.of(stage));
        run.advance(RunState.RUNNING);
        run.advance(RunState.COMPLETED);

        assertThrows(IllegalTransitionException.class, () -> run.advance(RunState.FAILED));
        assertEquals(RunState.COMPLETED, run.getState());
    }
}
