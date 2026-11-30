package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Unit coverage for the coded entity registry: rigid designators, slot
 * assignment, tier weighting and the not-found path.
 *
 * <p>These tests are falsification attempts, not confirmations: each one names
 * the concrete input that would break the zero-leak / deterministic-resolution
 * guarantee if the registry drifted.</p>
 */
class CodedEntityRegistryTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void registryExposesExactlyEightySixCodedEntities() {
        assertEquals(86, CodedEntityRegistry.ENTITY_COUNT);
        assertEquals(86, registry.entityIds().size());
    }

    @Test
    void everyEntityIdIsAZeroPaddedCodedDesignator() {
        Set<String> ids = registry.entityIds();
        assertTrue(ids.contains("ENT-001"), "first coded id must be ENT-001");
        assertTrue(ids.contains("ENT-086"), "last coded id must be ENT-086");
        assertFalse(ids.contains("ENT-000"), "ENT-000 must not exist");
        assertFalse(ids.contains("ENT-087"), "ENT-087 must not exist");
        for (String id : ids) {
            assertTrue(
                    id.matches("ENT-\\d{3}"),
                    "coded id must match ENT-NNN, got: " + id);
        }
    }

    @Test
    void everyEntityResolvesToASlotInTheZeroToTwelveRange() {
        assertEquals(13, CodedEntityRegistry.SLOT_COUNT);
        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "coded id must resolve: " + id);
            CodedEntity entity = resolution.entity().orElseThrow();
            assertTrue(
                    entity.slotId().matches("SLOT-(0[0-9]|1[0-2])"),
                    "slot must be SLOT-00..SLOT-12, got: " + entity.slotId());
        }
    }

    @Test
    void slotAssignmentIsDeterministicAndCoversEverySlot() {
        Set<String> slots = new java.util.TreeSet<>();
        for (String id : registry.entityIds()) {
            slots.add(registry.resolve(id).entity().orElseThrow().slotId());
        }
        assertEquals(13, slots.size(), "all 13 slots must be populated");
        assertEquals("SLOT-00", slots.iterator().next());

        // Rebuilding the registry must produce byte-identical resolution.
        CodedEntityRegistry rebuilt = CodedEntityRegistry.canonical();
        for (String id : registry.entityIds()) {
            assertEquals(
                    registry.resolve(id).entity().orElseThrow(),
                    rebuilt.resolve(id).entity().orElseThrow(),
                    "resolution must be deterministic for " + id);
        }
    }

    @Test
    void tierBoundariesFollowTheDeclaredWeightLayers() {
        assertEquals(Tier.T1, registry.resolve("ENT-001").entity().orElseThrow().tier());
        assertEquals(Tier.T1, registry.resolve("ENT-030").entity().orElseThrow().tier());
        assertEquals(Tier.T2, registry.resolve("ENT-031").entity().orElseThrow().tier());
        assertEquals(Tier.T2, registry.resolve("ENT-060").entity().orElseThrow().tier());
        assertEquals(Tier.T3, registry.resolve("ENT-061").entity().orElseThrow().tier());
        assertEquals(Tier.T3, registry.resolve("ENT-086").entity().orElseThrow().tier());
    }

    @Test
    void modernTierOutranksTransitionalWhichOutranksClassicalFloor() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());

        // Hard ceilings from the brief: T1 <= 1.5, T2 <= 4.0, T3 <= 8.0.
        assertEquals(1.0, Tier.T1.baseWeight(), 1e-9);
        assertEquals(1.5, Tier.T1.weightCeiling(), 1e-9);
        assertEquals(2.5, Tier.T2.baseWeight(), 1e-9);
        assertEquals(4.0, Tier.T2.weightCeiling(), 1e-9);
        assertEquals(5.0, Tier.T3.baseWeight(), 1e-9);
        assertEquals(8.0, Tier.T3.weightCeiling(), 1e-9);
    }

    @Test
    void entityCarriesItsTierWeights() {
        CodedEntity modern = registry.resolve("ENT-086").entity().orElseThrow();
        assertEquals(Tier.T3, modern.tier());
        assertEquals(Tier.T3.baseWeight(), modern.baseWeight(), 1e-9);
        assertEquals(Tier.T3.weightCeiling(), modern.weightCeiling(), 1e-9);
    }

    @Test
    void unknownAndNullIdsYieldNotFoundInsteadOfThrowing() {
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("not-a-coded-id").isFound());
        assertFalse(registry.resolve(null).isFound());
        assertTrue(registry.resolve("ENT-999").entity().isEmpty());
    }

    @Test
    void codedEntityEqualityIsValueBased() {
        CodedEntity a = registry.resolve("ENT-042").entity().orElseThrow();
        CodedEntity b = CodedEntityRegistry.canonical().resolve("ENT-042").entity().orElseThrow();
        CodedEntity c = registry.resolve("ENT-043").entity().orElseThrow();
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);
    }
}
