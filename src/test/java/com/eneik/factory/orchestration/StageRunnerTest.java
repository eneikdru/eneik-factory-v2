package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Retry loop behaviour with an injected fixed clock and deterministic id supplier,
 * so every run is reproducible.
 */
class StageRunnerTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    private static StageRunner runner() {
        AtomicInteger ids = new AtomicInteger();
        return new StageRunner(Clock.fixed(NOW, ZoneOffset.UTC), () -> "id-" + ids.incrementAndGet());
    }

    @Test
    void succeedsWithoutRetry() {
        StageExecution stage = new StageExecution("s", "build", 3);
        assertTrue(runner().run(stage, () -> true));
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
        assertEquals(1, stage.getAttemptCount());
    }

    @Test
    void retriesThenSucceeds() {
        StageExecution stage = new StageExecution("s", "build", 3);
        AtomicInteger calls = new AtomicInteger();
        assertTrue(runner().run(stage, () -> calls.incrementAndGet() >= 2));
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
        assertEquals(2, stage.getAttemptCount());
        assertEquals(AttemptOutcome.FAILED, stage.getAttempts().get(0).getOutcome());
        assertEquals(AttemptOutcome.SUCCEEDED, stage.getAttempts().get(1).getOutcome());
    }

    @Test
    void exhaustsRetryBudgetAndFails() {
        StageExecution stage = new StageExecution("s", "build", 2);
        assertFalse(runner().run(stage, () -> false));
        assertEquals(StageStatus.FAILED, stage.getStatus());
        assertEquals(2, stage.getAttemptCount());
    }

    @Test
    void treatsThrownExceptionAsFailedAttempt() {
        StageExecution stage = new StageExecution("s", "build", 2);
        AtomicInteger calls = new AtomicInteger();
        assertTrue(runner().run(stage, () -> {
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException("boom");
            }
            return true;
        }));
        assertEquals(2, stage.getAttemptCount());
        assertEquals(AttemptOutcome.FAILED, stage.getAttempts().get(0).getOutcome());
    }
}
