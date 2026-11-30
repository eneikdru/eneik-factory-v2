package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Retry-budget and retry-exhaustion behaviour of {@link StageExecution} and
 * {@link StageRunner}. Clock and id supplier are fixed so every run is
 * reproducible.
 */
class StageExecutionRetryTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-01-01T00:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);

    private static StageRunner fixedRunner() {
        AtomicInteger seq = new AtomicInteger();
        return new StageRunner(FIXED_CLOCK, () -> "attempt-" + seq.incrementAndGet());
    }

    @Test
    void successfulFirstAttemptSucceedsImmediately() {
        StageExecution stage = new StageExecution("s1", "build", 3);
        boolean ok = fixedRunner().run(stage, () -> true);
        assertTrue(ok);
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
        assertEquals(1, stage.getAttemptCount());
        assertEquals(AttemptOutcome.SUCCEEDED, stage.getAttempts().get(0).getOutcome());
    }

    @Test
    void retrySucceedsOnSecondAttempt() {
        StageExecution stage = new StageExecution("s2", "build", 3);
        AtomicInteger calls = new AtomicInteger();
        boolean ok = fixedRunner().run(stage, () -> calls.incrementAndGet() >= 2);
        assertTrue(ok);
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
        assertEquals(2, stage.getAttemptCount());
        assertEquals(AttemptOutcome.FAILED, stage.getAttempts().get(0).getOutcome());
        assertEquals(AttemptOutcome.SUCCEEDED, stage.getAttempts().get(1).getOutcome());
    }

    @Test
    void retryExhaustionFailsTheStage() {
        StageExecution stage = new StageExecution("s3", "build", 2);
        boolean ok = fixedRunner().run(stage, () -> false);
        assertFalse(ok);
        assertEquals(StageStatus.FAILED, stage.getStatus());
        assertEquals(2, stage.getAttemptCount());
        assertTrue(stage.isRetryBudgetExhausted());
        assertTrue(stage.failureReason().contains("build"));
        assertTrue(stage.failureReason().contains("2"));
    }

    @Test
    void thrownExceptionCountsAsFailedAttempt() {
        StageExecution stage = new StageExecution("s4", "build", 2);
        boolean ok = fixedRunner().run(stage, () -> {
            throw new IllegalStateException("boom");
        });
        assertFalse(ok);
        assertEquals(StageStatus.FAILED, stage.getStatus());
        assertEquals(2, stage.getAttemptCount());
    }

    @Test
    void recordingAttemptBeforeStartIsRejected() {
        StageExecution stage = new StageExecution("s5", "build", 2);
        StageAttempt attempt = new StageAttempt("a1", 1, AttemptOutcome.SUCCEEDED, null, FIXED_INSTANT);
        assertThrows(IllegalTransitionException.class, () -> stage.recordAttempt(attempt));
    }

    @Test
    void outOfOrderAttemptNumberIsRejected() {
        StageExecution stage = new StageExecution("s6", "build", 3);
        stage.start();
        StageAttempt wrong = new StageAttempt("a2", 2, AttemptOutcome.SUCCEEDED, null, FIXED_INSTANT);
        assertThrows(IllegalArgumentException.class, () -> stage.recordAttempt(wrong));
    }

    @Test
    void recordingAfterExhaustionIsRejected() {
        StageExecution stage = new StageExecution("s7", "build", 1);
        stage.start();
        stage.recordAttempt(new StageAttempt("a1", 1, AttemptOutcome.FAILED, "x", FIXED_INSTANT));
        StageAttempt extra = new StageAttempt("a2", 2, AttemptOutcome.SUCCEEDED, null, FIXED_INSTANT);
        assertThrows(IllegalStateException.class, () -> stage.recordAttempt(extra));
    }

    @Test
    void maxAttemptsBelowOneIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new StageExecution("s8", "build", 0));
    }

    @Test
    void runLifecycleRejectsIllegalTransitions() {
        OrchestrationRun run = new OrchestrationRun("r1");
        assertEquals(RunStatus.PENDING, run.getStatus());
        assertThrows(IllegalTransitionException.class, run::complete);
        run.start();
        assertEquals(RunStatus.RUNNING, run.getStatus());
        assertThrows(IllegalTransitionException.class, run::start);
        run.fail("nope");
        assertEquals(RunStatus.FAILED, run.getStatus());
        assertEquals("nope", run.getFailureReason());
        assertThrows(IllegalTransitionException.class, run::complete);
    }
}
