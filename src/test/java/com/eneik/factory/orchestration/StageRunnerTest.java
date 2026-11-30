package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * Retry loop behaviour. Clock and id supplier are injected with fixed values so
 * every assertion is reproducible (no wall clock, no random UUID).
 */
class StageRunnerTest {

    private static final Instant FIXED = Instant.parse("2026-01-01T00:00:00Z");

    private static StageRunner fixedRunner() {
        AtomicInteger ids = new AtomicInteger();
        Supplier<String> idSupplier = () -> "attempt-id-" + ids.incrementAndGet();
        return new StageRunner(Clock.fixed(FIXED, ZoneOffset.UTC), idSupplier);
    }

    private static Supplier<Boolean> sequence(Boolean... outcomes) {
        Deque<Boolean> queue = new ArrayDeque<>(List.of(outcomes));
        return () -> {
            Boolean next = queue.poll();
            if (next == null) {
                throw new AssertionError("action invoked more times than the retry budget allows");
            }
            return next;
        };
    }

    @Test
    void succeedsOnFirstAttempt() {
        StageExecution stage = new StageExecution("s", "build", 3);
        assertTrue(fixedRunner().run(stage, sequence(Boolean.TRUE)));
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
        assertEquals(1, stage.getAttemptCount());
        assertEquals(AttemptOutcome.SUCCEEDED, stage.getAttempts().get(0).getOutcome());
        assertEquals(FIXED, stage.getAttempts().get(0).getRecordedAt());
    }

    @Test
    void retriesUntilSuccess() {
        StageExecution stage = new StageExecution("s", "build", 3);
        assertTrue(fixedRunner().run(stage, sequence(Boolean.FALSE, Boolean.FALSE, Boolean.TRUE)));
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
        assertEquals(3, stage.getAttemptCount());
        assertEquals(AttemptOutcome.FAILED, stage.getAttempts().get(0).getOutcome());
        assertEquals(AttemptOutcome.FAILED, stage.getAttempts().get(1).getOutcome());
        assertEquals(AttemptOutcome.SUCCEEDED, stage.getAttempts().get(2).getOutcome());
    }

    @Test
    void retryExhaustionFailsTheStage() {
        StageExecution stage = new StageExecution("s", "build", 2);
        assertFalse(fixedRunner().run(stage, sequence(Boolean.FALSE, Boolean.FALSE)));
        assertEquals(StageStatus.FAILED, stage.getStatus());
        assertEquals(2, stage.getAttemptCount());
        assertTrue(stage.isRetryBudgetExhausted());
    }

    @Test
    void thrownExceptionCountsAsFailedAttempt() {
        StageExecution stage = new StageExecution("s", "build", 2);
        AtomicInteger calls = new AtomicInteger();
        Supplier<Boolean> action = () -> {
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException("transient");
            }
            return Boolean.TRUE;
        };
        assertTrue(fixedRunner().run(stage, action));
        assertEquals(2, stage.getAttemptCount());
        assertEquals(AttemptOutcome.FAILED, stage.getAttempts().get(0).getOutcome());
        assertEquals(AttemptOutcome.SUCCEEDED, stage.getAttempts().get(1).getOutcome());
    }

    @Test
    void attemptNumbersAreSequentialAndIdsAreInjected() {
        StageExecution stage = new StageExecution("s", "build", 3);
        fixedRunner().run(stage, sequence(Boolean.FALSE, Boolean.TRUE));
        assertEquals(1, stage.getAttempts().get(0).getAttemptNumber());
        assertEquals(2, stage.getAttempts().get(1).getAttemptNumber());
        assertEquals("attempt-id-1", stage.getAttempts().get(0).getId());
        assertEquals("attempt-id-2", stage.getAttempts().get(1).getId());
    }
}
