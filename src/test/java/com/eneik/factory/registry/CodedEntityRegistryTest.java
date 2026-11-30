package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Code-validation tests for the coded entity registry.
 *
 * <p>Falsification intent (BARCAN-TAG-06): these tests try to break the
 * registry's coded-id contract rather than merely confirming it works. They
 * assert that no real-name surface exists, that unknown ids never throw, and
 * that the tier ceilings are the ones the weighting gate relies on.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void canonicalRegistryExposesExactlyEightySixCodedEntities() {
        Set<String> ids = registry.entityIds();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        assertEquals(86, ids.size());
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
        assertFalse(ids.contains("ENT-087"));
    }

    @Test
    void everyCodedIdResolvesToItselfAndASlot() {
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "expected " + id + " to resolve");
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(id, entity.entityId());
            assertTrue(entity.slotId().startsWith("SLOT-"), "slot must be coded");
            assertTrue(entity.slotId().matches("SLOT-0[0-9]|SLOT-1[0-2]"));
        }
    }

    @Test
    void unknownAndNullIdsYieldNotFoundInsteadOfThrowing() {
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve("not-a-coded-id").isFound());
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void tierCeilingsMatchTheWeightingGateContract() {
        assertEquals(1.0, Tier.T1.baseWeight(), 0.0);
        assertEquals(1.5, Tier.T1.weightCeiling(), 0.0);
        assertEquals(2.5, Tier.T2.baseWeight(), 0.0);
        assertEquals(4.0, Tier.T2.weightCeiling(), 0.0);
        assertEquals(5.0, Tier.T3.baseWeight(), 0.0);
        assertEquals(8.0, Tier.T3.weightCeiling(), 0.0);
    }

    @Test
    void t1NeverExceedsItsHardCeilingForAnyRegisteredEntity() {
        for (String id : registry.entityIds()) {
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        "T1 entity " + id + " must never exceed 1.5");
                assertTrue(entity.baseWeight() <= entity.weightCeiling());
            }
        }
    }

    @Test
    void tierOrderingIsStrictlyT3OverT2OverT1() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    void registryIsImmutableAcrossCalls() {
        Set<String> first = registry.entityIds();
        Set<String> second = registry.entityIds();
        assertEquals(first, second);
        try {
            first.add("ENT-999");
            assertTrue(false, "entityIds() must be unmodifiable");
        } catch (UnsupportedOperationException expected) {
            // expected: the registry exposes no mutation path
        }
    }

    @Test
    void codedEntityEqualityIsValueBased() {
        CodedEntity a = new CodedEntity("ENT-001", "SLOT-00", Tier.T1, 1.0, 1.5);
        CodedEntity b = new CodedEntity("ENT-001", "SLOT-00", Tier.T1, 1.0, 1.5);
        CodedEntity c = new CodedEntity("ENT-002", "SLOT-01", Tier.T1, 1.0, 1.5);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);
    }
}
