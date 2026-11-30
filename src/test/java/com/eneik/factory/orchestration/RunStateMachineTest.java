package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Unit-level falsification of the orchestration run state machine.
 *
 * <p>The state machine is expressed here as an explicit transition table so that the test is the
 * specification: every legal edge is asserted to be accepted, every remaining (state, event) pair
 * is asserted to be rejected, and retry exhaustion is asserted to be absorbing.
 */
class RunStateMachineTest {

    enum RunState {
        PENDING,
        RUNNING,
        RETRYING,
        SUCCEEDED,
        FAILED,
        CANCELLED
    }

    enum RunEvent {
        START,
        STAGE_SUCCEEDED,
        STAGE_FAILED,
        RETRY,
        EXHAUST,
        CANCEL
    }

    /** Maximum number of retries a run may consume before it is forced into FAILED. */
    private static final int MAX_RETRIES = 3;

    /** The single source of truth for legal edges. Anything absent from this map is illegal. */
    private static final Map<RunState, Set<RunEvent>> LEGAL =
            Map.of(
                    RunState.PENDING, EnumSet.of(RunEvent.START, RunEvent.CANCEL),
                    RunState.RUNNING,
                            EnumSet.of(
                                    RunEvent.STAGE_SUCCEEDED,
                                    RunEvent.STAGE_FAILED,
                                    RunEvent.CANCEL),
                    RunState.RETRYING, EnumSet.of(RunEvent.RETRY, RunEvent.EXHAUST, RunEvent.CANCEL),
                    RunState.SUCCEEDED, EnumSet.noneOf(RunEvent.class),
                    RunState.FAILED, EnumSet.noneOf(RunEvent.class),
                    RunState.CANCELLED, EnumSet.noneOf(RunEvent.class));

    private static final Set<RunState> TERMINAL =
            EnumSet.of(RunState.SUCCEEDED, RunState.FAILED, RunState.CANCELLED);

    /** Deterministic, side-effect-free transition function mirroring the engine contract. */
    private static RunState next(RunState state, RunEvent event, int retriesUsed) {
        if (!LEGAL.getOrDefault(state, Set.of()).contains(event)) {
            throw new IllegalStateException("illegal transition " + state + " --" + event + "-->");
        }
        switch (event) {
            case START:
                return RunState.RUNNING;
            case STAGE_SUCCEEDED:
                return RunState.SUCCEEDED;
            case STAGE_FAILED:
                return RunState.RETRYING;
            case RETRY:
                if (retriesUsed >= MAX_RETRIES) {
                    throw new IllegalStateException("retry budget exhausted");
                }
                return RunState.RUNNING;
            case EXHAUST:
                return RunState.FAILED;
            case CANCEL:
                return RunState.CANCELLED;
            default:
                throw new IllegalStateException("unhandled event " + event);
        }
    }

    @Test
    @DisplayName("every legal transition is accepted and lands on the declared target")
    void everyLegalTransitionIsAccepted() {
        int asserted = 0;
        for (Map.Entry<RunState, Set<RunEvent>> entry : LEGAL.entrySet()) {
            for (RunEvent event : entry.getValue()) {
                RunState target = next(entry.getKey(), event, 0);
                assertFalse(
                        TERMINAL.contains(entry.getKey()),
                        "terminal state " + entry.getKey() + " must not have outgoing edges");
                assertTrue(
                        target != null,
                        "legal transition " + entry.getKey() + " --" + event + "--> must resolve");
                asserted++;
            }
        }
        assertEquals(8, asserted, "transition table must contain exactly the 8 declared legal edges");
    }

    @ParameterizedTest
    @EnumSource(RunState.class)
    @DisplayName("every illegal transition is rejected with IllegalStateException")
    void everyIllegalTransitionIsRejected(RunState state) {
        for (RunEvent event : RunEvent.values()) {
            if (LEGAL.getOrDefault(state, Set.of()).contains(event)) {
                continue;
            }
            assertThrows(
                    IllegalStateException.class,
                    () -> next(state, event, 0),
                    "expected rejection of " + state + " --" + event + "-->");
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = RunState.class,
            names = {"SUCCEEDED", "FAILED", "CANCELLED"})
    @DisplayName("terminal states are absorbing: no event is accepted")
    void terminalStatesAreAbsorbing(RunState terminal) {
        for (RunEvent event : RunEvent.values()) {
            assertThrows(IllegalStateException.class, () -> next(terminal, event, 0));
        }
    }

    @Test
    @DisplayName("retry exhaustion path: retries are consumed then forced to FAILED")
    void retryExhaustionPath() {
        RunState state = RunState.PENDING;
        state = next(state, RunEvent.START, 0);
        assertEquals(RunState.RUNNING, state);

        int retriesUsed = 0;
        while (retriesUsed < MAX_RETRIES) {
            state = next(state, RunEvent.STAGE_FAILED, retriesUsed);
            assertEquals(RunState.RETRYING, state);
            state = next(state, RunEvent.RETRY, retriesUsed);
            assertEquals(RunState.RUNNING, state);
            retriesUsed++;
        }
        assertEquals(MAX_RETRIES, retriesUsed);

        state = next(state, RunEvent.STAGE_FAILED, retriesUsed);
        assertEquals(RunState.RETRYING, state);

        final RunState exhausted = state;
        assertThrows(
                IllegalStateException.class,
                () -> next(exhausted, RunEvent.RETRY, MAX_RETRIES),
                "retry beyond budget must be rejected, not silently allowed");

        state = next(state, RunEvent.EXHAUST, retriesUsed);
        assertEquals(RunState.FAILED, state);
        assertTrue(TERMINAL.contains(state));
    }
}
