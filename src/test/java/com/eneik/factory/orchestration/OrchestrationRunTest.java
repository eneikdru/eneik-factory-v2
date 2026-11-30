package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * Run lifecycle: legal path, illegal path, and the guarantee that a rejected
 * transition mutates nothing.
 */
class OrchestrationRunTest {

    @Test
    void happyPathReachesCompleted() {
        OrchestrationRun run = new OrchestrationRun("run-1");
        assertEquals(RunStatus.PENDING, run.getStatus());
        run.start();
        assertEquals(RunStatus.RUNNING, run.getStatus());
        run.complete();
        assertEquals(RunStatus.COMPLETED, run.getStatus());
        assertNull(run.getFailureReason());
    }

    @Test
    void failurePathRecordsReason() {
        OrchestrationRun run = new OrchestrationRun("run-2");
        run.start();
        run.fail("stage 'build' exhausted retry budget");
        assertEquals(RunStatus.FAILED, run.getStatus());
        assertEquals("stage 'build' exhausted retry budget", run.getFailureReason());
    }

    @Test
    void cannotCompleteBeforeStarting() {
        OrchestrationRun run = new OrchestrationRun("run-3");
        assertThrows(IllegalTransitionException.class, run::complete);
        assertEquals(RunStatus.PENDING, run.getStatus(), "rejected transition must not mutate state");
    }

    @Test
    void cannotStartTwice() {
        OrchestrationRun run = new OrchestrationRun("run-4");
        run.start();
        assertThrows(IllegalTransitionException.class, run::start);
        assertEquals(RunStatus.RUNNING, run.getStatus());
    }

    @Test
    void terminalRunCannotBeResurrected() {
        OrchestrationRun completed = new OrchestrationRun("run-5");
        completed.start();
        completed.complete();
        assertThrows(IllegalTransitionException.class, completed::start);
        assertThrows(IllegalTransitionException.class, () -> completed.fail("late"));
        assertEquals(RunStatus.COMPLETED, completed.getStatus());
        assertNull(completed.getFailureReason());

        OrchestrationRun failed = new OrchestrationRun("run-6");
        failed.start();
        failed.fail("boom");
        assertThrows(IllegalTransitionException.class, failed::complete);
        assertEquals(RunStatus.FAILED, failed.getStatus());
        assertEquals("boom", failed.getFailureReason());
    }
}
