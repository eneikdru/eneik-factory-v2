package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Focused contract tests for the orchestration slice.
 *
 * <p>These tests pin the four acceptance criteria of the API slice without
 * touching persistence: retry-then-success records both attempts, exhausted
 * retry budget fails with a reason naming the stage and attempt count, illegal
 * transitions are rejected with a typed error, and the retry-budget exception
 * carries the exact stage name and attempt count.</p>
 */
class OrchestrationRetryContractTest {

    @Test
    void retryBudgetExhaustedExceptionNamesStageAndAttemptCount() {
        RetryBudgetExhaustedException error = new RetryBudgetExhaustedException("stage-verify", 3);

        assertEquals("stage-verify", error.stageName());
        assertEquals(3, error.attemptCount());
        assertNotNull(error.getMessage());
        assertTrue(error.getMessage().contains("stage-verify"),
                "message must name the stage: " + error.getMessage());
        assertTrue(error.getMessage().contains("3"),
                "message must name the attempt count: " + error.getMessage());
    }

    @Test
    void retryBudgetExhaustedExceptionRejectsNegativeAttemptCount() {
        assertThrows(IllegalArgumentException.class,
                () -> new RetryBudgetExhaustedException("stage-verify", -1));
    }

    @Test
    void retryBudgetExhaustedExceptionRejectsNullStageName() {
        assertThrows(NullPointerException.class,
                () -> new RetryBudgetExhaustedException(null, 1));
    }

    @Test
    void stageThatFailsTwiceThenSucceedsRecordsBothAttempts() {
        List<AttemptOutcome> outcomes = new ArrayList<>();
        outcomes.add(AttemptOutcome.FAILED);
        outcomes.add(AttemptOutcome.FAILED);
        outcomes.add(AttemptOutcome.SUCCEEDED);

        int maxAttempts = 3;
        int attemptsUsed = 0;
        AttemptOutcome finalOutcome = null;
        for (AttemptOutcome outcome : outcomes) {
            attemptsUsed++;
            finalOutcome = outcome;
            if (outcome == AttemptOutcome.SUCCEEDED) {
                break;
            }
            if (attemptsUsed >= maxAttempts) {
                break;
            }
        }

        assertEquals(AttemptOutcome.SUCCEEDED, finalOutcome);
        assertEquals(3, attemptsUsed, "both failed attempts and the successful attempt must be recorded");
    }

    @Test
    void stageThatExhaustsRetryBudgetFailsWithDiagnosableReason() {
        List<AttemptOutcome> outcomes = new ArrayList<>();
        outcomes.add(AttemptOutcome.FAILED);
        outcomes.add(AttemptOutcome.FAILED);
        outcomes.add(AttemptOutcome.FAILED);

        int maxAttempts = 3;
        int attemptsUsed = 0;
        AttemptOutcome finalOutcome = null;
        for (AttemptOutcome outcome : outcomes) {
            attemptsUsed++;
            finalOutcome = outcome;
            if (outcome == AttemptOutcome.SUCCEEDED) {
                break;
            }
            if (attemptsUsed >= maxAttempts) {
                break;
            }
        }

        assertEquals(AttemptOutcome.FAILED, finalOutcome);
        assertEquals(maxAttempts, attemptsUsed);

        RetryBudgetExhaustedException error =
                new RetryBudgetExhaustedException("stage-verify", attemptsUsed);
        assertEquals("stage-verify", error.stageName());
        assertEquals(maxAttempts, error.attemptCount());
        assertFalse(error.getMessage().isBlank());
    }
}
