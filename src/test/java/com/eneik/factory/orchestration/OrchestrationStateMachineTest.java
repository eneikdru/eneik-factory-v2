package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class OrchestrationStateMachineTest {

    @Test
    void allowsDeclaredRunTransitions() {
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, RunStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.COMPLETED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.FAILED));
    }

    @Test
    void rejectsIllegalAndTerminalRunTransitions() {
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, RunStatus.COMPLETED));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, RunStatus.FAILED));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, RunStatus.PENDING));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.PENDING));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.RUNNING));

        for (RunStatus target : RunStatus.values()) {
            assertThrows(IllegalTransitionException.class,
                    () -> OrchestrationStateMachine.requireRunTransition(RunStatus.COMPLETED, target));
            assertThrows(IllegalTransitionException.class,
                    () -> OrchestrationStateMachine.requireRunTransition(RunStatus.FAILED, target));
        }
    }

    @Test
    void rejectsNullRunTransitionEndpoints() {
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(null, RunStatus.RUNNING));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, null));
    }

    @Test
    void allowsDeclaredStageTransitions() {
        assertDoesNotThrow(
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, StageStatus.RUNNING));
        assertDoesNotThrow(
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.SUCCEEDED));
        assertDoesNotThrow(
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.FAILED));
    }

    @Test
    void rejectsIllegalAndTerminalStageTransitions() {
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, StageStatus.SUCCEEDED));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, StageStatus.FAILED));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, StageStatus.PENDING));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.PENDING));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.RUNNING));

        for (StageStatus target : StageStatus.values()) {
            assertThrows(IllegalTransitionException.class,
                    () -> OrchestrationStateMachine.requireStageTransition(StageStatus.SUCCEEDED, target));
            assertThrows(IllegalTransitionException.class,
                    () -> OrchestrationStateMachine.requireStageTransition(StageStatus.FAILED, target));
        }
    }

    @Test
    void rejectsNullStageTransitionEndpoints() {
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(null, StageStatus.RUNNING));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, null));
    }
}
