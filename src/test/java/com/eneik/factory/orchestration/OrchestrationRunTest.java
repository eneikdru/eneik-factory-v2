package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * Run lifecycle: happy path, failure path, and rejection of illegal transitions
 * without mutating state.
 */
class OrchestrationRunTest {

    @Test
    void startsPendingAndCompletes() {
        OrchestrationRun run = new OrchestrationRun("run-1");
        assertEquals(RunStatus.PENDING, run.getStatus());
        run.start();
        assertEquals(RunStatus.RUNNING, run.getStatus());
        run.complete();
        assertEquals(RunStatus.COMPLETED, run.getStatus());
        assertNull(run.getFailureReason());
    }

    @Test
    void failsWithReason() {
        OrchestrationRun run = new OrchestrationRun("run-2");
        run.start();
        run.fail("stage exploded");
        assertEquals(RunStatus.FAILED, run.getStatus());
        assertEquals("stage exploded", run.getFailureReason());
    }

    @Test
    void cannotCompleteBeforeStart() {
        OrchestrationRun run = new OrchestrationRun("run-3");
        assertThrows(IllegalTransitionException.class, run::complete);
        assertEquals(RunStatus.PENDING, run.getStatus());
    }

    @Test
    void cannotRestartAfterCompletion() {
        OrchestrationRun run = new OrchestrationRun("run-4");
        run.start();
        run.complete();
        assertThrows(IllegalTransitionException.class, run::start);
        assertEquals(RunStatus.COMPLETED, run.getStatus());
    }

    @Test
    void cannotFailAfterCompletion() {
        OrchestrationRun run = new OrchestrationRun("run-5");
        run.start();
        run.complete();
        assertThrows(IllegalTransitionException.class, () -> run.fail("late"));
        assertEquals(RunStatus.COMPLETED, run.getStatus());
        assertNull(run.getFailureReason());
    }
}
