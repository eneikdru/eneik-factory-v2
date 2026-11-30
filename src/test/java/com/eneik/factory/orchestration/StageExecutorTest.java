package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class StageExecutorTest {

    private static Supplier<StageOutcome> scripted(StageOutcome... outcomes) {
        Deque<StageOutcome> queue = new ArrayDeque<>();
        for (StageOutcome outcome : outcomes) {
            queue.add(outcome);
        }
        return () -> {
            StageOutcome next = queue.poll();
            return next == null ? StageOutcome.FAILED : next;
        };
    }

    @Test
    void failsTwiceThenSucceedsRecordsAllThreeAttempts() {
        StageExecutor executor = new StageExecutor(RetryPolicy.ofAttempts(3));

        StageResult result = executor.execute(
                "build",
                scripted(StageOutcome.FAILED, StageOutcome.FAILED, StageOutcome.SUCCEEDED));

        assertTrue(result.isSuccess());
        assertEquals(3, result.attemptCount());
        assertEquals(StageOutcome.FAILED, result.attempts().get(0).outcome());
        assertEquals(StageOutcome.FAILED, result.attempts().get(1).outcome());
        assertEquals(StageOutcome.SUCCEEDED, result.attempts().get(2).outcome());
        assertEquals(1, result.attempts().get(0).attemptNumber());
        assertEquals(3, result.attempts().get(2).attemptNumber());
    }

    @Test
    void exhaustedBudgetFailsWithStageAndAttemptCountInReason() {
        StageExecutor executor = new StageExecutor(RetryPolicy.ofAttempts(2));

        StageResult result = executor.execute(
                "deploy",
                scripted(StageOutcome.FAILED, StageOutcome.FAILED, StageOutcome.SUCCEEDED));

        assertFalse(result.isSuccess());
        assertEquals(2, result.attemptCount());
        assertTrue(result.failureReason().contains("deploy"), result.failureReason());
        assertTrue(result.failureReason().contains("2 attempt"), result.failureReason());
    }

    @Test
    void abortedStageStopsImmediately() {
        StageExecutor executor = new StageExecutor(RetryPolicy.ofAttempts(5));

        StageResult result = executor.execute(
                "verify",
                scripted(StageOutcome.ABORTED, StageOutcome.SUCCEEDED));

        assertFalse(result.isSuccess());
        assertEquals(1, result.attemptCount());
        assertTrue(result.failureReason().contains("verify"), result.failureReason());
    }
}
