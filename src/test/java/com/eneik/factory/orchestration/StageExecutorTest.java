package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class StageExecutorTest {

    @Test
    void failsTwiceThenSucceedsAndRecordsBothAttempts() {
        AtomicInteger calls = new AtomicInteger();
        StageExecutor executor = new StageExecutor(3);

        StageOutcome outcome = executor.execute("build", () -> {
            if (calls.incrementAndGet() < 3) {
                throw new IllegalStateException("transient");
            }
            return null;
        });

        assertTrue(outcome.succeeded());
        assertEquals(3, outcome.attemptCount());
        assertFalse(outcome.attempts().get(0).success());
        assertFalse(outcome.attempts().get(1).success());
        assertTrue(outcome.attempts().get(2).success());
    }

    @Test
    void exhaustedBudgetFailsWithStageAndAttemptCount() {
        StageExecutor executor = new StageExecutor(2);

        StageOutcome outcome = executor.execute("deploy", () -> {
            throw new IllegalStateException("permanent");
        });

        assertFalse(outcome.succeeded());
        assertEquals(2, outcome.attemptCount());
        String reason = StageExecutor.failureReason(outcome);
        assertTrue(reason.contains("deploy"));
        assertTrue(reason.contains("2 attempt"));
    }
}
