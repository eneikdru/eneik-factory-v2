package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * End-to-end operator journey over the orchestration surface: a run is started,
 * a stage fails, the run fails, and a retry succeeds. Every state change is
 * captured in an ordered observation log so the operator-visible sequence is
 * asserted explicitly rather than inferred from a final status alone.
 */
class OperatorRunJourneyTest {

    private static final Instant FIXED = Instant.parse("2026-01-01T00:00:00Z");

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
    void startFailRetryJourneyExposesEveryStateChange() {
        List<String> observed = new ArrayList<>();
        AtomicInteger ids = new AtomicInteger();
        StageRunner runner = new StageRunner(
                Clock.fixed(FIXED, ZoneOffset.UTC), () -> "attempt-" + ids.incrementAndGet());

        OrchestrationRun run = new OrchestrationRun("run-journey");
        observed.add("run:" + run.getStatus());

        run.start();
        observed.add("run:" + run.getStatus());

        StageExecution firstTry = new StageExecution("stage-1", "build", 1);
        boolean firstSucceeded = runner.run(firstTry, sequence(Boolean.FALSE));
        observed.add("stage:" + firstTry.getStatus());
        assertFalse(firstSucceeded);
        assertEquals(StageStatus.FAILED, firstTry.getStatus());

        run.fail(firstTry.failureReason());
        observed.add("run:" + run.getStatus());
        assertEquals(RunStatus.FAILED, run.getStatus());
        assertNotNull(run.getFailureReason());

        // Operator retries: a fresh run over the same stage name, with budget for one retry.
        OrchestrationRun retry = new OrchestrationRun("run-journey-retry");
        retry.start();
        observed.add("retry:" + retry.getStatus());
        StageExecution secondTry = new StageExecution("stage-2", "build", 2);
        boolean retrySucceeded = runner.run(secondTry, sequence(Boolean.FALSE, Boolean.TRUE));
        observed.add("stage:" + secondTry.getStatus());
        assertTrue(retrySucceeded);
        retry.complete();
        observed.add("retry:" + retry.getStatus());

        assertEquals(List.of(
                "run:PENDING",
                "run:RUNNING",
                "stage:FAILED",
                "run:FAILED",
                "retry:RUNNING",
                "stage:SUCCEEDED",
                "retry:COMPLETED"), observed);
        assertEquals(2, secondTry.getAttemptCount(), "the retry records both attempts");
    }
}
