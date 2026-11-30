package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class RunStateMachineTest {

    private static final class InMemoryStore implements RunStateMachine.RunStore {
        private final Map<String, RunState> states = new HashMap<>();

        @Override
        public Optional<RunState> findState(String runId) {
            return Optional.ofNullable(states.get(runId));
        }

        @Override
        public boolean compareAndSetState(String runId, RunState expected, RunState target) {
            if (states.get(runId) != expected) {
                return false;
            }
            states.put(runId, target);
            return true;
        }
    }

    @Test
    void illegalTransitionIsRejectedAndNothingIsPersisted() {
        InMemoryStore store = new InMemoryStore();
        store.states.put("run-1", RunState.SUCCEEDED);
        RunStateMachine machine = new RunStateMachine(store);

        assertThrows(IllegalTransitionException.class,
                () -> machine.transition("run-1", RunState.RUNNING));
        assertEquals(RunState.SUCCEEDED, store.states.get("run-1"));
    }

    @Test
    void legalTransitionIsPersisted() {
        InMemoryStore store = new InMemoryStore();
        store.states.put("run-2", RunState.PENDING);
        RunStateMachine machine = new RunStateMachine(store);

        assertEquals(RunState.RUNNING, machine.transition("run-2", RunState.RUNNING));
        assertEquals(RunState.RUNNING, store.states.get("run-2"));
    }
}
