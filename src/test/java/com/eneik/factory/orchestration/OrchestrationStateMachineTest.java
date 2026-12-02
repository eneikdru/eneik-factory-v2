package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class OrchestrationStateMachineTest {

    @Test
    void allowsValidRunTransitions() {
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, RunStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.COMPLETED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.FAILED));
    }

    @Test
    void rejectsIllegalAndTerminalRunTransitions() {
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, RunStatus.COMPLETED));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.COMPLETED, RunStatus.RUNNING));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.FAILED, RunStatus.RUNNING));
    }

    @Test
    void allowsValidStageTransitions() {
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, StageStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.SUCCEEDED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.FAILED));
    }

    @Test
    void rejectsIllegalAndTerminalStageTransitions() {
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, StageStatus.SUCCEEDED));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.SUCCEEDED, StageStatus.FAILED));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.FAILED, StageStatus.RUNNING));
    }
}
