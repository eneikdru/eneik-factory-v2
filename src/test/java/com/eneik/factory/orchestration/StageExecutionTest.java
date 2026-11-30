package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * Stage retry budget and attempt-history semantics, including retry exhaustion.
 */
class StageExecutionTest {

    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

    private static StageAttempt attempt(int number, AttemptOutcome outcome) {
        return new StageAttempt("attempt-" + number, number, outcome, null, T0);
    }

    @Test
    void rejectsNonPositiveRetryBudget() {
        assertThrows(IllegalArgumentException.class, () -> new StageExecution("s", "build", 0));
    }

    @Test
    void successOnFirstAttemptSucceedsImmediately() {
        StageExecution stage = new StageExecution("s", "build", 3);
        stage.start();
        assertTrue(stage.recordAttempt(attempt(1, AttemptOutcome.SUCCEEDED)));
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
        assertEquals(1, stage.getAttemptCount());
    }

    @Test
    void failureWithBudgetRemainingKeepsStageRunning() {
        StageExecution stage = new StageExecution("s", "build", 3);
        stage.start();
        assertFalse(stage.recordAttempt(attempt(1, AttemptOutcome.FAILED)));
        assertEquals(StageStatus.RUNNING, stage.getStatus());
        assertFalse(stage.isRetryBudgetExhausted());
    }

    @Test
    void retryExhaustionFailsTheStageWithDiagnosableReason() {
        StageExecution stage = new StageExecution("s", "build", 2);
        stage.start();
        assertFalse(stage.recordAttempt(attempt(1, AttemptOutcome.FAILED)));
        assertFalse(stage.recordAttempt(attempt(2, AttemptOutcome.FAILED)));
        assertEquals(StageStatus.FAILED, stage.getStatus());
        assertTrue(stage.isRetryBudgetExhausted());
        assertEquals(2, stage.getAttemptCount());
        assertEquals("Stage 'build' exhausted retry budget after 2 of 2 attempts", stage.failureReason());
    }

    @Test
    void recordingBeyondExhaustedBudgetIsRejected() {
        StageExecution stage = new StageExecution("s", "build", 1);
        stage.start();
        stage.recordAttempt(attempt(1, AttemptOutcome.FAILED));
        assertEquals(StageStatus.FAILED, stage.getStatus());
        assertThrows(IllegalStateException.class,
                () -> stage.recordAttempt(attempt(2, AttemptOutcome.FAILED)));
        assertEquals(1, stage.getAttemptCount(), "rejected attempt must not be recorded");
    }

    @Test
    void attemptBeforeStartIsRejected() {
        StageExecution stage = new StageExecution("s", "build", 2);
        assertThrows(IllegalTransitionException.class,
                () -> stage.recordAttempt(attempt(1, AttemptOutcome.SUCCEEDED)));
        assertEquals(StageStatus.PENDING, stage.getStatus());
        assertEquals(0, stage.getAttemptCount());
    }

    @Test
    void outOfOrderAttemptNumberIsRejected() {
        StageExecution stage = new StageExecution("s", "build", 3);
        stage.start();
        assertThrows(IllegalArgumentException.class,
                () -> stage.recordAttempt(attempt(2, AttemptOutcome.SUCCEEDED)));
        assertEquals(0, stage.getAttemptCount());
    }

    @Test
    void attemptHistoryIsUnmodifiable() {
        StageExecution stage = new StageExecution("s", "build", 2);
        stage.start();
        stage.recordAttempt(attempt(1, AttemptOutcome.SUCCEEDED));
        assertThrows(UnsupportedOperationException.class,
                () -> stage.getAttempts().add(attempt(2, AttemptOutcome.FAILED)));
    }
}
