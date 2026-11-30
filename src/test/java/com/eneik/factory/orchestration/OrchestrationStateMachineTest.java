package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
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
 * Unit verification of the orchestration state machine.
 *
 * <p>Every legal transition is asserted to be accepted and every illegal transition
 * is asserted to be rejected with {@link IllegalTransitionException}, including the
 * retry-exhaustion path. All nondeterminism (clock, ids) is injected and fixed.</p>
 */
class OrchestrationStateMachineTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-01-01T00:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);

    // ---- Run transitions -------------------------------------------------

    @Test
    void legalRunTransitionsAreAccepted() {
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, RunStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.COMPLETED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.FAILED));
    }

    @Test
    void illegalRunTransitionsAreRejected() {
        RunStatus[] all = RunStatus.values();
        for (RunStatus from : all) {
            for (RunStatus to : all) {
                boolean legal = (from == RunStatus.PENDING && to == RunStatus.RUNNING)
                        || (from == RunStatus.RUNNING && (to == RunStatus.COMPLETED || to == RunStatus.FAILED));
                if (legal) {
                    continue;
                }
                IllegalTransitionException ex = assertThrows(
                        IllegalTransitionException.class,
                        () -> OrchestrationStateMachine.requireRunTransition(from, to),
                        "expected rejection for " + from + " -> " + to);
                assertEquals("run", ex.getEntity());
                assertEquals(String.valueOf(from), ex.getFrom());
                assertEquals(String.valueOf(to), ex.getTo());
            }
        }
    }

    @Test
    void terminalRunStatusesAreTerminal() {
        assertTrue(RunStatus.COMPLETED.isTerminal());
        assertTrue(RunStatus.FAILED.isTerminal());
        assertFalse(RunStatus.PENDING.isTerminal());
        assertFalse(RunStatus.RUNNING.isTerminal());
    }

    @Test
    void runLifecycleHappyPath() {
        OrchestrationRun run = new OrchestrationRun("run-1");
        assertEquals(RunStatus.PENDING, run.getStatus());
        run.start();
        assertEquals(RunStatus.RUNNING, run.getStatus());
        run.complete();
        assertEquals(RunStatus.COMPLETED, run.getStatus());
    }

    @Test
    void runCannotCompleteBeforeStarting() {
        OrchestrationRun run = new OrchestrationRun("run-2");
        assertThrows(IllegalTransitionException.class, run::complete);
        assertEquals(RunStatus.PENDING, run.getStatus());
    }

    @Test
    void runCannotRestartAfterTerminal() {
        OrchestrationRun run = new OrchestrationRun("run-3");
        run.start();
        run.fail("boom");
        assertEquals(RunStatus.FAILED, run.getStatus());
        assertEquals("boom", run.getFailureReason());
        assertThrows(IllegalTransitionException.class, run::start);
        assertThrows(IllegalTransitionException.class, run::complete);
    }

    // ---- Stage transitions -----------------------------------------------

    @Test
    void legalStageTransitionsAreAccepted() {
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, StageStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.SUCCEEDED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.FAILED));
    }

    @Test
    void illegalStageTransitionsAreRejected() {
        StageStatus[] all = StageStatus.values();
        for (StageStatus from : all) {
            for (StageStatus to : all) {
                boolean legal = (from == StageStatus.PENDING && to == StageStatus.RUNNING)
                        || (from == StageStatus.RUNNING && (to == StageStatus.SUCCEEDED || to == StageStatus.FAILED));
                if (legal) {
                    continue;
                }
                IllegalTransitionException ex = assertThrows(
                        IllegalTransitionException.class,
                        () -> OrchestrationStateMachine.requireStageTransition(from, to),
                        "expected rejection for " + from + " -> " + to);
                assertEquals("stage", ex.getEntity());
            }
        }
    }

    @Test
    void terminalStageStatusesAreTerminal() {
        assertTrue(StageStatus.SUCCEEDED.isTerminal());
        assertTrue(StageStatus.FAILED.isTerminal());
        assertFalse(StageStatus.PENDING.isTerminal());
        assertFalse(StageStatus.RUNNING.isTerminal());
    }

    @Test
    void stageSucceedsOnFirstAttempt() {
        StageExecution stage = new StageExecution("s1", "build", 3);
        StageRunner runner = new StageRunner(FIXED_CLOCK, seededIds());
        boolean ok = runner.run(stage, () -> true);
        assertTrue(ok);
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
        assertEquals(1, stage.getAttemptCount());
        assertEquals(AttemptOutcome.SUCCEEDED, stage.getAttempts().get(0).getOutcome());
    }

    @Test
    void stageRetriesUntilSuccess() {
        StageExecution stage = new StageExecution("s2", "test", 3);
        StageRunner runner = new StageRunner(FIXED_CLOCK, seededIds());
        AtomicInteger calls = new AtomicInteger();
        boolean ok = runner.run(stage, () -> calls.incrementAndGet() >= 2);
        assertTrue(ok);
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
        assertEquals(2, stage.getAttemptCount());
        assertEquals(AttemptOutcome.FAILED, stage.getAttempts().get(0).getOutcome());
        assertEquals(AttemptOutcome.SUCCEEDED, stage.getAttempts().get(1).getOutcome());
    }

    @Test
    void stageFailsWhenRetryBudgetExhausted() {
        StageExecution stage = new StageExecution("s3", "deploy", 2);
        StageRunner runner = new StageRunner(FIXED_CLOCK, seededIds());
        boolean ok = runner.run(stage, () -> false);
        assertFalse(ok);
        assertEquals(StageStatus.FAILED, stage.getStatus());
        assertEquals(2, stage.getAttemptCount());
        assertTrue(stage.isRetryBudgetExhausted());
        assertTrue(stage.failureReason().contains("deploy"));
        assertTrue(stage.failureReason().contains("2 of 2"));
    }

    @Test
    void stageTreatsThrownExceptionAsFailedAttempt() {
        StageExecution stage = new StageExecution("s4", "flaky", 2);
        StageRunner runner = new StageRunner(FIXED_CLOCK, seededIds());
        AtomicInteger calls = new AtomicInteger();
        boolean ok = runner.run(stage, () -> {
            if (calls.incrementAndGet() == 1) {
                throw new RuntimeException("transient");
            }
            return true;
        });
        assertTrue(ok);
        assertEquals(2, stage.getAttemptCount());
        assertEquals(AttemptOutcome.FAILED, stage.getAttempts().get(0).getOutcome());
    }

    @Test
    void recordingAttemptAfterExhaustionIsRejected() {
        StageExecution stage = new StageExecution("s5", "bounded", 1);
        stage.start();
        StageAttempt first = new StageAttempt("a1", 1, AttemptOutcome.FAILED, "fail", FIXED_INSTANT);
        assertFalse(stage.recordAttempt(first));
        assertEquals(StageStatus.FAILED, stage.getStatus());
        StageAttempt extra = new StageAttempt("a2", 2, AttemptOutcome.SUCCEEDED, null, FIXED_INSTANT);
        assertThrows(IllegalTransitionException.class, () -> stage.recordAttempt(extra));
    }

    @Test
    void attemptNumberMustBeSequential() {
        StageExecution stage = new StageExecution("s6", "seq", 3);
        stage.start();
        StageAttempt wrong = new StageAttempt("a1", 2, AttemptOutcome.SUCCEEDED, null, FIXED_INSTANT);
        assertThrows(IllegalArgumentException.class, () -> stage.recordAttempt(wrong));
    }

    @Test
    void maxAttemptsMustBePositive() {
        assertThrows(IllegalArgumentException.class, () -> new StageExecution("s7", "bad", 0));
    }

    private static java.util.function.Supplier<String> seededIds() {
        Deque<String> ids = new ArrayDeque<>();
        for (int i = 1; i <= 16; i++) {
            ids.add("attempt-" + i);
        }
        return ids::poll;
    }
}
