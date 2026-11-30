package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.weight.EffectiveWeightCalculator;
import com.eneik.factory.weight.Tier;
import com.eneik.factory.weight.WeightValidationException;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry and the effective weight
 * calculator. Each test attempts to break an invariant rather than merely
 * confirm a happy path.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();
    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();

    @Test
    void registryExposesExactlyEightySixCodedEntities() {
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
        assertFalse(ids.contains("ENT-087"));
    }

    @Test
    void everyCodedEntityResolvesToItself() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected " + id + " to resolve");
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(id, entity.entityId());
            assertNotNull(entity.slotId());
            assertNotNull(entity.tier());
        }
    }

    @Test
    void unknownAndNullIdsYieldNotFoundRatherThanThrowing() {
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve("not-a-coded-id").isFound());
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void slotAssignmentIsDeterministicAndBounded() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            int slotIndex = Integer.parseInt(entity.slotId().substring("SLOT-".length()));
            assertTrue(slotIndex >= 0 && slotIndex < CodedEntityRegistry.SLOT_COUNT,
                    "slot index out of range for " + id + ": " + entity.slotId());
        }
        CodedEntity first = registry.resolve("ENT-001").entity().orElseThrow();
        CodedEntity again = CodedEntityRegistry.canonical().resolve("ENT-001").entity().orElseThrow();
        assertEquals(first.slotId(), again.slotId());
        assertEquals(first.tier(), again.tier());
    }

    @Test
    void t1NeverExceedsItsHardCeilingUnderAnyMultiplier() {
        double[] multipliers = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : multipliers) {
            double effective = calculator.compute(Tier.T1, multiplier);
            assertTrue(effective <= 1.5d,
                    "T1 exceeded 1.5 at multiplier " + multiplier + ": " + effective);
        }
    }

    @Test
    void everyTierRespectsItsOwnCeiling() {
        for (Tier tier : Tier.values()) {
            double effective = calculator.compute(tier, 1_000_000.0d);
            assertTrue(effective <= tier.ceiling(),
                    tier + " exceeded ceiling " + tier.ceiling() + ": " + effective);
        }
    }

    @Test
    void invalidMultipliersAreRejectedWithTypedErrors() {
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, null));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, -1.0d));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, Double.NaN));
        assertThrows(WeightValidationException.class, () -> calculator.compute(Tier.T1, Double.POSITIVE_INFINITY));
        assertThrows(WeightValidationException.class, () -> calculator.compute(null, 1.0d));
    }

    @Test
    void computationIsBitIdenticalForIdenticalInputs() {
        double first = calculator.compute(Tier.T2, 1.3d);
        double second = calculator.compute(Tier.T2, 1.3d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }
}
