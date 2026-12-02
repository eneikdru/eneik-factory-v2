package com.eneik.factory;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.orchestration.IllegalTransitionException;
import com.eneik.factory.orchestration.OrchestrationStateMachine;
import com.eneik.factory.orchestration.RunStatus;
import com.eneik.factory.orchestration.StageStatus;
import com.eneik.factory.registry.CodedEntityRegistry;
import com.eneik.factory.weight.EffectiveWeightCalculator;
import com.eneik.factory.weight.Tier;
import com.eneik.factory.weight.WeightValidationException;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Targeted falsification harness for core main-branch invariants:
 * weight ceiling clamping, state-machine transition guards, and coded entity registry.
 */
class MainBranchTestSuite {

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void effectiveWeightNeverExceedsTierCeilingUnderExtremeMultipliers() {
        for (Tier tier : Tier.values()) {
            assertEquals(tier.ceiling(), calculator.compute(tier, 1000.0d),
                    () -> "Tier " + tier + " exceeded ceiling with large multiplier");
            assertEquals(tier.ceiling(), calculator.compute(tier, Double.MAX_VALUE),
                    () -> "Tier " + tier + " exceeded ceiling with MAX_VALUE multiplier");
            assertEquals(0.0d, calculator.compute(tier, 0.0d));

            double first = calculator.compute(tier, 1.25d);
            double second = calculator.compute(tier, 1.25d);
            assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second),
                    "Effective weight computation must be bit-identical for identical inputs");
        }
    }

    @Test
    void effectiveWeightRejectsInvalidInputs() {
        Tier sampleTier = Tier.values()[0];
        assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0d));
        assertThrows(WeightValidationException.class, () -> calculator.compute(sampleTier, null));
        assertThrows(WeightValidationException.class, () -> calculator.compute(sampleTier, -0.01d));
        assertThrows(WeightValidationException.class, () -> calculator.compute(sampleTier, Double.NaN));
        assertThrows(WeightValidationException.class, () -> calculator.compute(sampleTier, Double.POSITIVE_INFINITY));
    }

    @Test
    void orchestrationStateMachineEnforcesRunAndStageTransitions() {
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, RunStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.COMPLETED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireRunTransition(RunStatus.RUNNING, RunStatus.FAILED));

        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.COMPLETED, RunStatus.RUNNING));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.FAILED, RunStatus.PENDING));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireRunTransition(RunStatus.PENDING, RunStatus.COMPLETED));

        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, StageStatus.RUNNING));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.SUCCEEDED));
        assertDoesNotThrow(() -> OrchestrationStateMachine.requireStageTransition(StageStatus.RUNNING, StageStatus.FAILED));

        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.SUCCEEDED, StageStatus.RUNNING));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.FAILED, StageStatus.PENDING));
        assertThrows(IllegalTransitionException.class,
                () -> OrchestrationStateMachine.requireStageTransition(StageStatus.PENDING, StageStatus.SUCCEEDED));
    }

    @Test
    void codedEntityRegistryContainsCanonicalAnonymizedSet() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        Set<String> ids = registry.entityIds();

        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
        assertFalse(ids.contains("ENT-000"));
        assertFalse(ids.contains("ENT-087"));
        for (String id : ids) {
            assertTrue(id.matches("^ENT-\\d{3}$"), () -> "Unexpected entity id format: " + id);
        }
    }
}
