package com.eneik.factory.verification;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.orchestration.CandidateSelector;
import com.eneik.factory.orchestration.IllegalTransitionException;
import com.eneik.factory.orchestration.OrchestrationStateMachine;
import com.eneik.factory.orchestration.RunStatus;
import com.eneik.factory.orchestration.StageStatus;
import com.eneik.factory.registry.CodedEntityRegistry;
import com.eneik.factory.weight.EffectiveWeightCalculator;
import com.eneik.factory.weight.Tier;
import com.eneik.factory.weight.WeightValidationException;
import com.eneik.factory.weights.WeightReadModelService;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Targeted falsification harness pinning core domain invariants without requiring
 * an external database.
 */
class FalsificationHarnessTest {

    @Test
    void effectiveWeightNeverExceedsTierCeilingAndRejectsInvalidInputs() {
        EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

        double clampedT1 = calculator.compute(Tier.T1, 100.0d);
        assertEquals(Tier.T1.ceiling(), clampedT1, 1e-9);
        assertTrue(Tier.T1.ceiling() <= 1.5d + 1e-9, "T1 hard ceiling must not exceed 1.5");
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());

        assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0d));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, null));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, -0.1d));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, Double.NaN));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY));
    }

    @Test
    void orchestrationStateMachineAllowsValidTransitionsAndRejectsIllegalOnes() {
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, RunStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.COMPLETED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.FAILED));

        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, RunStatus.COMPLETED));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.COMPLETED, RunStatus.RUNNING));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.FAILED, RunStatus.RUNNING));

        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, StageStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.SUCCEEDED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.FAILED));

        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, StageStatus.SUCCEEDED));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.SUCCEEDED, StageStatus.RUNNING));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.FAILED, StageStatus.SUCCEEDED));
    }

    @Test
    void candidateSelectorHandlesEmptyAndNullInputsDeterministically() {
        assertTrue(CandidateSelector.order(List.of()).isEmpty());
        assertNull(CandidateSelector.next(List.of()));
        assertThrows(NullPointerException.class, () -> CandidateSelector.order(null));
    }

    @Test
    void codedEntityRegistryContainsCanonicalEntitiesAndHandlesUnknownIds() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        assertEquals(86, CodedEntityRegistry.ENTITY_COUNT);
        assertEquals(13, CodedEntityRegistry.SLOT_COUNT);
        assertEquals(86, registry.entityIds().size());
        assertTrue(registry.entityIds().contains("ENT-001"));
        assertTrue(registry.entityIds().contains("ENT-086"));
        assertNotNull(registry.resolve(null));
        assertNotNull(registry.resolve("ENT-999"));
    }

    @Test
    void weightReadModelServiceRejectsNullRepository() {
        assertThrows(NullPointerException.class, () -> new WeightReadModelService(null));
    }
}
