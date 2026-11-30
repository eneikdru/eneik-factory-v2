package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class RunStateMachineTest {

    @Test
    void legalTransitionIsAccepted() {
        RunStateMachine machine = new RunStateMachine();
        assertEquals(RunState.RUNNING, machine.transition("r1", RunState.PENDING, RunState.RUNNING));
    }

    @Test
    void illegalTransitionIsRejectedWithTypedError() {
        RunStateMachine machine = new RunStateMachine();

        IllegalTransitionException error = assertThrows(
                IllegalTransitionException.class,
                () -> machine.transition("r1", RunState.SUCCEEDED, RunState.RUNNING));

        assertEquals("r1", error.runId());
        assertEquals(RunState.SUCCEEDED, error.from());
        assertEquals(RunState.RUNNING, error.to());
    }

    @Test
    void terminalStatesHaveNoOutgoingEdges() {
        assertEquals(0, RunState.SUCCEEDED.allowedNext().size());
        assertEquals(0, RunState.FAILED.allowedNext().size());
    }
}
