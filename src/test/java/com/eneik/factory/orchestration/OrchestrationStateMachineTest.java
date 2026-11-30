package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Exhaustive transition matrix for the orchestration state machine.
 *
 * <p>Every (from, to) pair of both enums is asserted: legal pairs must not throw,
 * illegal pairs must throw {@link IllegalTransitionException}. This is a
 * falsification test - it fails if any undeclared transition is silently allowed.</p>
 */
class OrchestrationStateMachineTest {

    @Test
    void legalRunTransitionsAreAccepted() {
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, RunStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.COMPLETED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.FAILED));
    }

    @ParameterizedTest
    @EnumSource(RunStatus.class)
    void everyOtherRunTransitionIsRejected(RunStatus from) {
        for (RunStatus to : RunStatus.values()) {
            boolean legal = (from == RunStatus.PENDING && to == RunStatus.RUNNING)
                    || (from == RunStatus.RUNNING && (to == RunStatus.COMPLETED || to == RunStatus.FAILED));
            if (legal) {
                assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(from, to));
            } else {
                IllegalTransitionException e = assertThrows(
                        IllegalTransitionException.class,
                        () -> OrchestrationStateMachine.requireRunTransition(from, to),
                        "expected rejection for " + from + " -> " + to);
                assertEquals("run", e.getEntity());
                assertEquals(String.valueOf(from), e.getFrom());
                assertEquals(String.valueOf(to), e.getTo());
            }
        }
    }

    @Test
    void terminalRunStatusesHaveNoOutgoingTransitions() {
        assertTrue(RunStatus.COMPLETED.isTerminal());
        assertTrue(RunStatus.FAILED.isTerminal());
        for (RunStatus to : RunStatus.values()) {
            assertThrows(IllegalTransitionException.class,
                    () -> OrchestrationStateMachine.requireRunTransition(RunStatus.COMPLETED, to));
            assertThrows(IllegalTransitionException.class,
                    () -> OrchestrationStateMachine.requireRunTransition(RunStatus.FAILED, to));
        }
    }

    @Test
    void legalStageTransitionsAreAccepted() {
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, StageStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.SUCCEEDED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.FAILED));
    }

    @ParameterizedTest
    @EnumSource(StageStatus.class)
    void everyOtherStageTransitionIsRejected(StageStatus from) {
        for (StageStatus to : StageStatus.values()) {
            boolean legal = (from == StageStatus.PENDING && to == StageStatus.RUNNING)
                    || (from == StageStatus.RUNNING && (to == StageStatus.SUCCEEDED || to == StageStatus.FAILED));
            if (legal) {
                assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(from, to));
            } else {
                IllegalTransitionException e = assertThrows(
                        IllegalTransitionException.class,
                        () -> OrchestrationStateMachine.requireStageTransition(from, to),
                        "expected rejection for " + from + " -> " + to);
                assertEquals("stage", e.getEntity());
            }
        }
    }

    @Test
    void terminalStageStatusesHaveNoOutgoingTransitions() {
        assertTrue(StageStatus.SUCCEEDED.isTerminal());
        assertTrue(StageStatus.FAILED.isTerminal());
        for (StageStatus to : StageStatus.values()) {
            assertThrows(IllegalTransitionException.class,
                    () -> OrchestrationStateMachine.requireStageTransition(StageStatus.SUCCEEDED, to));
            assertThrows(IllegalTransitionException.class,
                    () -> OrchestrationStateMachine.requireStageTransition(StageStatus.FAILED, to));
        }
    }
}
