package com.eneik.factory.engine;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Unit coverage: every legal transition accepted, every illegal one rejected. */
class TransitionTableTest {

    @Test
    void legalTransitionsAreAccepted() {
        assertTrue(TransitionTable.isLegal(RunState.PENDING, RunState.RUNNING));
        assertTrue(TransitionTable.isLegal(RunState.PENDING, RunState.FAILED));
        assertTrue(TransitionTable.isLegal(RunState.RUNNING, RunState.RETRYING));
        assertTrue(TransitionTable.isLegal(RunState.RUNNING, RunState.COMPLETED));
        assertTrue(TransitionTable.isLegal(RunState.RUNNING, RunState.FAILED));
        assertTrue(TransitionTable.isLegal(RunState.RETRYING, RunState.RUNNING));
        assertTrue(TransitionTable.isLegal(RunState.RETRYING, RunState.FAILED));
    }

    @Test
    void everyOtherPairIsIllegal() {
        for (RunState from : RunState.values()) {
            for (RunState to : RunState.values()) {
                boolean expected = TransitionTable.successors(from).contains(to);
                assertTrue(expected == TransitionTable.isLegal(from, to),
                        "Mismatch for " + from + " -> " + to);
            }
        }
    }

    @Test
    void terminalStatesHaveNoSuccessors() {
        assertTrue(TransitionTable.successors(RunState.COMPLETED).isEmpty());
        assertTrue(TransitionTable.successors(RunState.FAILED).isEmpty());
        assertFalse(TransitionTable.isLegal(RunState.COMPLETED, RunState.RUNNING));
        assertFalse(TransitionTable.isLegal(RunState.FAILED, RunState.COMPLETED));
    }

    @Test
    void nullsAreRejected() {
        assertFalse(TransitionTable.isLegal(null, RunState.RUNNING));
        assertFalse(TransitionTable.isLegal(RunState.RUNNING, null));
    }
}
