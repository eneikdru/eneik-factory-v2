package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class OrchestrationRunTest {

    @Test
    void stageFailingTwiceThenSucceedingContinuesAndRecordsBothAttempts() {
        Stage stage = new Stage("build", 3);
        OrchestrationRun run = new OrchestrationRun("run-1", List.of(stage));
        AtomicInteger calls = new AtomicInteger();

        run.execute((name, attempt) -> calls.incrementAndGet() >= 3);

        assertEquals(RunStatus.SUCCEEDED, run.status());
        assertEquals(3, stage.attemptCount());
        assertFalse(stage.attempts().get(0).succeeded());
        assertFalse(stage.attempts().get(1).succeeded());
        assertTrue(stage.attempts().get(2).succeeded());
    }

    @Test
    void exhaustedRetryBudgetFailsRunWithStageAndAttemptCount() {
        Stage stage = new Stage("deploy", 2);
        OrchestrationRun run = new OrchestrationRun("run-2", List.of(stage));

        run.execute((name, attempt) -> false);

        assertEquals(RunStatus.FAILED, run.status());
        assertEquals(Optional.of("stage 'deploy' exhausted retry budget after 2 attempt(s)"),
                run.failureReason());
        assertEquals(2, stage.attemptCount());
    }

    @Test
    void illegalTransitionIsRejectedWithTypedErrorAndNoStatePersisted() {
        Stage stage = new Stage("build", 1);
        stage.recordAttempt(true, "succeeded");

        IllegalTransitionException error = assertThrows(IllegalTransitionException.class,
                () -> stage.recordAttempt(false, "failed"));

        assertEquals("stage build", error.entity());
        assertEquals(StageStatus.SUCCEEDED, stage.status());
        assertEquals(1, stage.attemptCount());
    }

    @Test
    void terminalRunRejectsFurtherExecution() {
        Stage stage = new Stage("build", 1);
        OrchestrationRun run = new OrchestrationRun("run-3", List.of(stage));
        run.execute((name, attempt) -> true);

        assertThrows(IllegalTransitionException.class, () -> run.execute((name, attempt) -> true));
        assertEquals(RunStatus.SUCCEEDED, run.status());
    }
}
