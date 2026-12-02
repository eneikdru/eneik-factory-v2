package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class OrchestrationFalsificationTest {

    private static final double EPSILON = 1e-9;

    @Test
    void effectiveWeightEnforcesTierCeilingsAndBaseWeights() {
        assertEquals(EffectiveWeight.T1_BASE, EffectiveWeight.of("T1", 0.0), EPSILON);
        assertEquals(EffectiveWeight.T1_CEILING, EffectiveWeight.of("T1", 1000.0), EPSILON);

        assertEquals(EffectiveWeight.T2_BASE, EffectiveWeight.of("T2", 0.0), EPSILON);
        assertEquals(EffectiveWeight.T2_CEILING, EffectiveWeight.of("T2", 1000.0), EPSILON);

        assertEquals(EffectiveWeight.T3_BASE, EffectiveWeight.of("T3", 0.0), EPSILON);
        assertEquals(EffectiveWeight.T3_CEILING, EffectiveWeight.of("T3", 1000.0), EPSILON);
    }

    @Test
    void effectiveWeightRejectsNegativeScoresAndUnknownTiers() {
        assertThrows(IllegalArgumentException.class, () -> EffectiveWeight.of("T1", -0.01));
        assertThrows(IllegalArgumentException.class, () -> EffectiveWeight.of("T4", 1.0));
        assertThrows(IllegalArgumentException.class, () -> EffectiveWeight.of(null, 1.0));
    }

    @Test
    void candidateSelectorOrdersByEffectiveWeightDescendingThenIdAscending() {
        CandidateSelector.Candidate t1Max = new CandidateSelector.Candidate("ENT-001", "T1", 10.0);
        CandidateSelector.Candidate t2Max = new CandidateSelector.Candidate("ENT-002", "T2", 10.0);
        CandidateSelector.Candidate t3Min = new CandidateSelector.Candidate("ENT-003", "T3", 0.0);

        List<CandidateSelector.Candidate> ordered = CandidateSelector.order(List.of(t1Max, t2Max, t3Min));
        assertEquals(List.of("ENT-003", "ENT-002", "ENT-001"),
                ordered.stream().map(CandidateSelector.Candidate::getId).toList());
        assertEquals("ENT-003", CandidateSelector.next(List.of(t1Max, t2Max, t3Min)).getId());

        CandidateSelector.Candidate tieB = new CandidateSelector.Candidate("ENT-010", "T2", 0.5);
        CandidateSelector.Candidate tieA = new CandidateSelector.Candidate("ENT-005", "T2", 0.5);
        List<CandidateSelector.Candidate> tied = CandidateSelector.order(List.of(tieB, tieA));
        assertEquals(List.of("ENT-005", "ENT-010"),
                tied.stream().map(CandidateSelector.Candidate::getId).toList());

        assertNull(CandidateSelector.next(List.of()));
    }

    @Test
    void stateMachineAllowsDeclaredTransitionsAndRejectsIllegalOnes() {
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, RunStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.COMPLETED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.FAILED));

        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, RunStatus.COMPLETED));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.COMPLETED, RunStatus.RUNNING));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.FAILED, RunStatus.PENDING));

        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, StageStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.SUCCEEDED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.FAILED));

        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, StageStatus.SUCCEEDED));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.SUCCEEDED, StageStatus.RUNNING));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.FAILED, StageStatus.RUNNING));
    }
}
