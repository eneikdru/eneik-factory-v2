package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class StageRunnerTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

    private static StageRunner runner() {
        AtomicInteger seq = new AtomicInteger();
        return new StageRunner(FIXED_CLOCK, () -> "attempt-" + seq.incrementAndGet());
    }

    @Test
    void stageThatFailsTwiceThenSucceedsContinuesAndRecordsBothAttempts() {
        StageExecution stage = new StageExecution("stage-1", "build", 3);
        AtomicInteger calls = new AtomicInteger();
        boolean ok = runner().run(stage, () -> calls.incrementAndGet() >= 3);

        assertTrue(ok);
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
        assertEquals(3, stage.getAttemptCount());
        assertEquals(AttemptOutcome.FAILED, stage.getAttempts().get(0).getOutcome());
        assertEquals(AttemptOutcome.FAILED, stage.getAttempts().get(1).getOutcome());
        assertEquals(AttemptOutcome.SUCCEEDED, stage.getAttempts().get(2).getOutcome());
        assertEquals(1, stage.getAttempts().get(0).getAttemptNumber());
        assertEquals(2, stage.getAttempts().get(1).getAttemptNumber());
        assertEquals(3, stage.getAttempts().get(2).getAttemptNumber());
    }

    @Test
    void exhaustedRetryBudgetFailsWithReasonNamingStageAndAttemptCount() {
        StageExecution stage = new StageExecution("stage-2", "deploy", 2);
        boolean ok = runner().run(stage, () -> false);

        assertFalse(ok);
        assertEquals(StageStatus.FAILED, stage.getStatus());
        assertEquals(2, stage.getAttemptCount());
        String reason = stage.failureReason();
        assertTrue(reason.contains("deploy"), reason);
        assertTrue(reason.contains("2"), reason);
    }

    @Test
    void throwingActionCountsAsFailedAttempt() {
        StageExecution stage = new StageExecution("stage-3", "test", 2);
        boolean ok = runner().run(stage, () -> {
            throw new IllegalStateException("boom");
        });

        assertFalse(ok);
        assertEquals(2, stage.getAttemptCount());
        assertEquals(StageStatus.FAILED, stage.getStatus());
    }
}
