package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * Stage retry budget and attempt recording, including retry-exhaustion paths.
 */
class StageExecutionTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    private static StageAttempt attempt(int number, AttemptOutcome outcome) {
        return new StageAttempt("a-" + number, number, outcome, null, NOW);
    }

    @Test
    void rejectsNonPositiveMaxAttempts() {
        assertThrows(IllegalArgumentException.class, () -> new StageExecution("s", "build", 0));
    }

    @Test
    void succeedsOnFirstAttempt() {
        StageExecution stage = new StageExecution("s", "build", 3);
        stage.start();
        assertTrue(stage.recordAttempt(attempt(1, AttemptOutcome.SUCCEEDED)));
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
        assertEquals(1, stage.getAttemptCount());
    }

    @Test
    void retriesUntilBudgetExhaustedThenFails() {
        StageExecution stage = new StageExecution("s", "build", 2);
        stage.start();
        assertFalse(stage.recordAttempt(attempt(1, AttemptOutcome.FAILED)));
        assertEquals(StageStatus.RUNNING, stage.getStatus());
        assertFalse(stage.recordAttempt(attempt(2, AttemptOutcome.FAILED)));
        assertEquals(StageStatus.FAILED, stage.getStatus());
        assertTrue(stage.isRetryBudgetExhausted());
        assertEquals("Stage 'build' exhausted retry budget after 2 of 2 attempts", stage.failureReason());
    }

    @Test
    void rejectsAttemptWhenBudgetAlreadyExhausted() {
        StageExecution stage = new StageExecution("s", "build", 1);
        stage.start();
        assertFalse(stage.recordAttempt(attempt(1, AttemptOutcome.FAILED)));
        assertEquals(StageStatus.FAILED, stage.getStatus());
        assertThrows(IllegalTransitionException.class,
                () -> stage.recordAttempt(attempt(2, AttemptOutcome.FAILED)));
    }

    @Test
    void rejectsAttemptBeforeStart() {
        StageExecution stage = new StageExecution("s", "build", 3);
        assertThrows(IllegalTransitionException.class,
                () -> stage.recordAttempt(attempt(1, AttemptOutcome.SUCCEEDED)));
        assertEquals(StageStatus.PENDING, stage.getStatus());
    }

    @Test
    void rejectsOutOfOrderAttemptNumber() {
        StageExecution stage = new StageExecution("s", "build", 3);
        stage.start();
        assertThrows(IllegalArgumentException.class,
                () -> stage.recordAttempt(attempt(2, AttemptOutcome.SUCCEEDED)));
        assertEquals(0, stage.getAttemptCount());
    }

    @Test
    void cannotStartTwice() {
        StageExecution stage = new StageExecution("s", "build", 3);
        stage.start();
        assertThrows(IllegalTransitionException.class, stage::start);
    }
}
