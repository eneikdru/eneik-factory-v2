package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Exhaustive transition matrix for the orchestration state machine.
 *
 * <p>Every legal transition is asserted to pass and every illegal transition is
 * asserted to be rejected with {@link IllegalTransitionException}. This is a
 * falsification test: it actively tries every (from, to) pair rather than only
 * the happy path.</p>
 */
class OrchestrationStateMachineTest {

    @Test
    void everyLegalRunTransitionIsAccepted() {
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, RunStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.COMPLETED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.FAILED));
    }

    @Test
    void everyIllegalRunTransitionIsRejected() {
        for (RunStatus from : RunStatus.values()) {
            for (RunStatus to : RunStatus.values()) {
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
    void everyLegalStageTransitionIsAccepted() {
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, StageStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.SUCCEEDED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.FAILED));
    }

    @Test
    void everyIllegalStageTransitionIsRejected() {
        for (StageStatus from : StageStatus.values()) {
            for (StageStatus to : StageStatus.values()) {
                boolean legal = (from == StageStatus.PENDING && to == StageStatus.RUNNING)
                        || (from == StageStatus.RUNNING
                            && (to == StageStatus.SUCCEEDED || to == StageStatus.FAILED));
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
    void terminalRunStatusesAreTerminal() {
        assertTrue(RunStatus.COMPLETED.isTerminal());
        assertTrue(RunStatus.FAILED.isTerminal());
        assertTrue(!RunStatus.PENDING.isTerminal());
        assertTrue(!RunStatus.RUNNING.isTerminal());
    }

    @Test
    void terminalStageStatusesAreTerminal() {
        assertTrue(StageStatus.SUCCEEDED.isTerminal());
        assertTrue(StageStatus.FAILED.isTerminal());
        assertTrue(!StageStatus.PENDING.isTerminal());
        assertTrue(!StageStatus.RUNNING.isTerminal());
    }
}
