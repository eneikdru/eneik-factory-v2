package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Exhaustive transition matrix for the single transition authority.
 *
 * <p>Every (from, to) pair of both enums is asserted: legal pairs must not throw,
 * illegal pairs must throw {@link IllegalTransitionException} naming the entity and
 * both endpoints. Nothing is sampled - the matrix is complete by construction.</p>
 */
class OrchestrationStateMachineTest {

    private static final Set<RunStatus> LEGAL_RUN_TRANSITIONS = EnumSet.of(
            RunStatus.PENDING, RunStatus.RUNNING, RunStatus.COMPLETED, RunStatus.FAILED);

    @Test
    void legalRunTransitionsAreAccepted() {
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(
                RunStatus.PENDING, RunStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(
                RunStatus.RUNNING, RunStatus.COMPLETED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(
                RunStatus.RUNNING, RunStatus.FAILED));
    }

    @Test
    void everyOtherRunTransitionIsRejected() {
        Set<RunStatus> legal = EnumSet.of(
                RunStatus.PENDING,
                RunStatus.RUNNING,
                RunStatus.COMPLETED,
                RunStatus.FAILED);
        int legalPairs = 0;
        int rejectedPairs = 0;
        for (RunStatus from : legal) {
            for (RunStatus to : legal) {
                boolean isLegal = (from == RunStatus.PENDING && to == RunStatus.RUNNING)
                        || (from == RunStatus.RUNNING && to == RunStatus.COMPLETED)
                        || (from == RunStatus.RUNNING && to == RunStatus.FAILED);
                if (isLegal) {
                    assertDoesNotThrow(
                            () -> OrchestrationStateMachine.requireRunTransition(from, to),
                            "expected legal run transition " + from + " -> " + to);
                    legalPairs++;
                } else {
                    IllegalTransitionException ex = assertThrows(
                            IllegalTransitionException.class,
                            () -> OrchestrationStateMachine.requireRunTransition(from, to),
                            "expected rejection of run transition " + from + " -> " + to);
                    assertEquals("run", ex.getEntity());
                    assertEquals(from.name(), ex.getFrom());
                    assertEquals(to.name(), ex.getTo());
                    rejectedPairs++;
                }
            }
        }
        assertEquals(3, legalPairs, "exactly three legal run transitions are declared");
        assertEquals(13, rejectedPairs, "the remaining 13 run pairs must be rejected");
    }

    @Test
    void legalStageTransitionsAreAccepted() {
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(
                StageStatus.PENDING, StageStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(
                StageStatus.RUNNING, StageStatus.SUCCEEDED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(
                StageStatus.RUNNING, StageStatus.FAILED));
    }

    @Test
    void everyOtherStageTransitionIsRejected() {
        int legalPairs = 0;
        int rejectedPairs = 0;
        for (StageStatus from : StageStatus.values()) {
            for (StageStatus to : StageStatus.values()) {
                boolean isLegal = (from == StageStatus.PENDING && to == StageStatus.RUNNING)
                        || (from == StageStatus.RUNNING && to == StageStatus.SUCCEEDED)
                        || (from == StageStatus.RUNNING && to == StageStatus.FAILED);
                if (isLegal) {
                    assertDoesNotThrow(
                            () -> OrchestrationStateMachine.requireStageTransition(from, to),
                            "expected legal stage transition " + from + " -> " + to);
                    legalPairs++;
                } else {
                    IllegalTransitionException ex = assertThrows(
                            IllegalTransitionException.class,
                            () -> OrchestrationStateMachine.requireStageTransition(from, to),
                            "expected rejection of stage transition " + from + " -> " + to);
                    assertEquals("stage", ex.getEntity());
                    assertEquals(from.name(), ex.getFrom());
                    assertEquals(to.name(), ex.getTo());
                    rejectedPairs++;
                }
            }
        }
        assertEquals(3, legalPairs, "exactly three legal stage transitions are declared");
        assertEquals(13, rejectedPairs, "the remaining 13 stage pairs must be rejected");
    }

    @ParameterizedTest
    @EnumSource(RunStatus.class)
    void terminalRunStatusesAreTerminal(RunStatus status) {
        assertEquals(status == RunStatus.COMPLETED || status == RunStatus.FAILED, status.isTerminal());
    }

    @ParameterizedTest
    @EnumSource(StageStatus.class)
    void terminalStageStatusesAreTerminal(StageStatus status) {
        assertEquals(status == StageStatus.SUCCEEDED || status == StageStatus.FAILED, status.isTerminal());
    }

    @Test
    void illegalTransitionMessageNamesBothEndpoints() {
        IllegalTransitionException ex = assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.COMPLETED, RunStatus.RUNNING));
        assertTrue(ex.getMessage().contains("COMPLETED"), ex.getMessage());
        assertTrue(ex.getMessage().contains("RUNNING"), ex.getMessage());
    }
}
