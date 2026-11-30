package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Unit coverage for the orchestration state machine: every legal transition is
 * accepted, every illegal transition is rejected before any mutation, and the
 * retry-exhaustion path is asserted explicitly.
 */
class OrchestrationStateMachineTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void legalRunTransitionsAreAccepted() {
        OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, RunStatus.RUNNING);
        OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.COMPLETED);
        OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.FAILED);
    }

    @Test
    void illegalRunTransitionsAreRejected() {
        assertIllegalRun(RunStatus.PENDING, RunStatus.COMPLETED);
        assertIllegalRun(RunStatus.PENDING, RunStatus.FAILED);
        assertIllegalRun(RunStatus.PENDING, RunStatus.PENDING);
        assertIllegalRun(RunStatus.RUNNING, RunStatus.PENDING);
        assertIllegalRun(RunStatus.RUNNING, RunStatus.RUNNING);
        assertIllegalRun(RunStatus.COMPLETED, RunStatus.RUNNING);
        assertIllegalRun(RunStatus.COMPLETED, RunStatus.FAILED);
        assertIllegalRun(RunStatus.FAILED, RunStatus.RUNNING);
        assertIllegalRun(RunStatus.FAILED, RunStatus.COMPLETED);
    }

    @Test
    void legalStageTransitionsAreAccepted() {
        OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, StageStatus.RUNNING);
        OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.SUCCEEDED);
        OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.FAILED);
    }

    @Test
    void illegalStageTransitionsAreRejected() {
        assertIllegalStage(StageStatus.PENDING, StageStatus.SUCCEEDED);
        assertIllegalStage(StageStatus.PENDING, StageStatus.FAILED);
        assertIllegalStage(StageStatus.PENDING, StageStatus.PENDING);
        assertIllegalStage(StageStatus.RUNNING, StageStatus.PENDING);
        assertIllegalStage(StageStatus.RUNNING, StageStatus.RUNNING);
        assertIllegalStage(StageStatus.SUCCEEDED, StageStatus.RUNNING);
        assertIllegalStage(StageStatus.SUCCEEDED, StageStatus.FAILED);
        assertIllegalStage(StageStatus.FAILED, StageStatus.RUNNING);
        assertIllegalStage(StageStatus.FAILED, StageStatus.SUCCEEDED);
    }

    @Test
    void rejectedRunTransitionPersistsNothing() {
        OrchestrationRun run = new OrchestrationRun("run-1");
        assertThrows(IllegalTransitionException.class, run::complete);
        assertEquals(RunStatus.PENDING, run.getStatus());
    }

    @Test
    void rejectedStageTransitionPersistsNothing() {
        StageExecution stage = new StageExecution("stage-1", "build", 2);
        assertThrows(IllegalTransitionException.class, () -> stage.recordAttempt(
                new StageAttempt("a-1", 1, AttemptOutcome.SUCCEEDED, null, FIXED_CLOCK.instant())));
        assertEquals(StageStatus.PENDING, stage.getStatus());
        assertEquals(0, stage.getAttemptCount());
    }

    @Test
    void terminalStatusesAreReportedAsTerminal() {
        assertTrue(RunStatus.COMPLETED.isTerminal());
        assertTrue(RunStatus.FAILED.isTerminal());
        assertFalse(RunStatus.PENDING.isTerminal());
        assertFalse(RunStatus.RUNNING.isTerminal());
        assertTrue(StageStatus.SUCCEEDED.isTerminal());
        assertTrue(StageStatus.FAILED.isTerminal());
        assertFalse(StageStatus.PENDING.isTerminal());
        assertFalse(StageStatus.RUNNING.isTerminal());
    }

    @Test
    void stageSucceedsOnFirstAttempt() {
        StageExecution stage = new StageExecution("stage-1", "build", 3);
        StageRunner runner = new StageRunner(FIXED_CLOCK, seededIds());

        boolean ok = runner.run(stage, () -> true);

        assertTrue(ok);
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
        assertEquals(1, stage.getAttemptCount());
    }

    @Test
    void stageRetriesUntilSuccessWithinBudget() {
        StageExecution stage = new StageExecution("stage-1", "build", 3);
        StageRunner runner = new StageRunner(FIXED_CLOCK, seededIds());
        Deque<Boolean> script = new ArrayDeque<>();
        script.add(Boolean.FALSE);
        script.add(Boolean.FALSE);
        script.add(Boolean.TRUE);

        boolean ok = runner.run(stage, script::poll);

        assertTrue(ok);
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
        assertEquals(3, stage.getAttemptCount());
    }

    @Test
    void retryExhaustionFailsTheStageWithDiagnosableReason() {
        StageExecution stage = new StageExecution("stage-1", "build", 2);
        StageRunner runner = new StageRunner(FIXED_CLOCK, seededIds());
        AtomicInteger calls = new AtomicInteger();

        boolean ok = runner.run(stage, () -> {
            calls.incrementAndGet();
            return false;
        });

        assertFalse(ok);
        assertEquals(StageStatus.FAILED, stage.getStatus());
        assertEquals(2, stage.getAttemptCount());
        assertEquals(2, calls.get());
        assertTrue(stage.isRetryBudgetExhausted());
        assertTrue(stage.failureReason().contains("build"));
        assertTrue(stage.failureReason().contains("2 of 2"));
    }

    @Test
    void thrownActionCountsAsFailedAttemptAndStillExhaustsBudget() {
        StageExecution stage = new StageExecution("stage-1", "build", 2);
        StageRunner runner = new StageRunner(FIXED_CLOCK, seededIds());

        boolean ok = runner.run(stage, () -> {
            throw new IllegalStateException("boom");
        });

        assertFalse(ok);
        assertEquals(StageStatus.FAILED, stage.getStatus());
        assertEquals(2, stage.getAttemptCount());
    }

    @Test
    void recordingAfterExhaustionIsRejected() {
        StageExecution stage = new StageExecution("stage-1", "build", 1);
        StageRunner runner = new StageRunner(FIXED_CLOCK, seededIds());
        runner.run(stage, () -> false);

        assertThrows(IllegalTransitionException.class, () -> stage.recordAttempt(
                new StageAttempt("a-2", 2, AttemptOutcome.SUCCEEDED, null, FIXED_CLOCK.instant())));
    }

    private static void assertIllegalRun(RunStatus from, RunStatus to) {
        IllegalTransitionException ex = assertThrows(
                IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(from, to));
        assertEquals("run", ex.getEntity());
        assertEquals(String.valueOf(from), ex.getFrom());
        assertEquals(String.valueOf(to), ex.getTo());
    }

    private static void assertIllegalStage(StageStatus from, StageStatus to) {
        IllegalTransitionException ex = assertThrows(
                IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(from, to));
        assertEquals("stage", ex.getEntity());
        assertEquals(String.valueOf(from), ex.getFrom());
        assertEquals(String.valueOf(to), ex.getTo());
    }

    private static java.util.function.Supplier<String> seededIds() {
        AtomicInteger counter = new AtomicInteger();
        return () -> "attempt-" + counter.incrementAndGet();
    }
}
