package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StageExecutionTest {

    @Test
    void failsTwiceThenSucceedsWithinPolicy() {
        StageExecution stage = new StageExecution("build", new RetryPolicy(3));

        assertEquals(StageState.RUNNING, stage.recordAttempt(false, "boom-1"));
        assertEquals(StageState.RUNNING, stage.recordAttempt(false, "boom-2"));
        assertEquals(StageState.SUCCEEDED, stage.recordAttempt(true, null));

        assertEquals(3, stage.getAttemptCount());
        assertTrue(stage.getAttempts().get(0).getFailureReason().equals("boom-1"));
        assertTrue(stage.getAttempts().get(1).getFailureReason().equals("boom-2"));
        assertTrue(stage.getAttempts().get(2).isSucceeded());
    }

    @Test
    void exhaustsRetryBudget() {
        StageExecution stage = new StageExecution("test", new RetryPolicy(2));

        assertEquals(StageState.RUNNING, stage.recordAttempt(false, "boom-1"));
        assertEquals(StageState.EXHAUSTED, stage.recordAttempt(false, "boom-2"));
        assertEquals(2, stage.getAttemptCount());
    }

    @Test
    void terminalStageRejectsFurtherAttempts() {
        StageExecution stage = new StageExecution("deploy", new RetryPolicy(1));
        stage.recordAttempt(false, "boom");

        IllegalTransitionException ex = assertThrows(IllegalTransitionException.class,
                () -> stage.recordAttempt(true, null));
        assertEquals("EXHAUSTED", ex.getFrom());
        assertEquals("RUNNING", ex.getTo());
    }
}
