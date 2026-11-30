package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class OrchestrationRunTest {

    @Test
    void stageThatFailsTwiceThenSucceedsContinuesAndRecordsAllAttempts() {
        OrchestrationRun run = new OrchestrationRun("run-1", new RetryPolicy(3));

        run.recordAttempt("build", false);
        run.recordAttempt("build", false);
        run.recordAttempt("build", true);

        assertEquals(RunState.RUNNING, run.getState());
        assertEquals(3, run.getAttempts().size());
        assertEquals(1, run.getAttempts().get(0).getAttemptNumber());
        assertEquals(2, run.getAttempts().get(1).getAttemptNumber());
        assertEquals(3, run.getAttempts().get(2).getAttemptNumber());
        assertTrue(run.getAttempts().get(2).isSucceeded());
        assertNull(run.getFailureReason());
    }

    @Test
    void exhaustedRetryBudgetFailsRunWithStageAndAttemptCount() {
        OrchestrationRun run = new OrchestrationRun("run-2", new RetryPolicy(2));

        run.recordAttempt("test", false);
        run.recordAttempt("test", false);

        assertEquals(RunState.FAILED, run.getState());
        FailureReason reason = run.getFailureReason();
        assertEquals("test", reason.getStageName());
        assertEquals(2, reason.getAttemptCount());
        assertTrue(reason.toString().contains("test"));
        assertTrue(reason.toString().contains("2"));
    }

    @Test
    void illegalTransitionIsRejectedAndNoStateIsPersisted() {
        OrchestrationRun run = new OrchestrationRun("run-3", new RetryPolicy(1));

        IllegalTransitionException error = assertThrows(
                IllegalTransitionException.class,
                () -> run.transitionTo(RunState.SUCCEEDED));

        assertEquals(RunState.PENDING, error.getFrom());
        assertEquals(RunState.SUCCEEDED, error.getTo());
        assertEquals(RunState.PENDING, run.getState());
        assertTrue(run.getAttempts().isEmpty());
    }

    @Test
    void terminalRunRejectsFurtherAttempts() {
        OrchestrationRun run = new OrchestrationRun("run-4", new RetryPolicy(1));
        run.recordAttempt("deploy", false);
        assertEquals(RunState.FAILED, run.getState());

        assertThrows(IllegalTransitionException.class, () -> run.recordAttempt("deploy", true));
        assertEquals(1, run.getAttempts().size());
    }

    @Test
    void successfulRunReachesSucceeded() {
        OrchestrationRun run = new OrchestrationRun("run-5", new RetryPolicy(2));
        run.recordAttempt("build", true);
        run.succeed();

        assertEquals(RunState.SUCCEEDED, run.getState());
        assertTrue(run.getState().isTerminal());
        assertFalse(run.getState().canTransitionTo(RunState.RUNNING));
    }
}
