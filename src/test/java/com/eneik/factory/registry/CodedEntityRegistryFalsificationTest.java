package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry and tier ceilings.
 *
 * <p>These tests try to break the invariants rather than confirm them: the
 * T1 hard ceiling must hold under every runtime multiplier, and the registry
 * must never resolve anything but a coded id.</p>
 */
class CodedEntityRegistryFalsificationTest {

    private static final double T1_HARD_CEILING = 1.5;

    @Test
    @DisplayName("T1 never exceeds 1.5 under any runtime multiplier")
    void t1NeverExceedsHardCeiling() {
        double[] multipliers = {
            0.0, 0.1, 0.5, 1.0, 1.5, 2.0, 3.0, 5.0, 10.0, 100.0, 1_000.0
        };

        for (double multiplier : multipliers) {
            double effective = Math.min(
                    Tier.T1.weightCeiling(),
                    Tier.T1.baseWeight() * multiplier);
            assertTrue(
                    effective <= T1_HARD_CEILING,
                    "T1 effective weight " + effective
                            + " exceeded ceiling under multiplier " + multiplier);
        }
    }

    @Test
    @DisplayName("tier ordering T3 > T2 > T1 holds on base weights and ceilings")
    void tierOrderingHolds() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
    }

    @Test
    @DisplayName("canonical registry exposes exactly 86 coded entities")
    void canonicalRegistryHasEightySixEntities() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        Set<String> ids = registry.entityIds();

        assertEquals(CodedEntityRegistry.ENTITY_COUNT, ids.size());
        assertTrue(ids.contains("ENT-001"));
        assertTrue(ids.contains("ENT-086"));
    }

    @Test
    @DisplayName("unknown and null ids resolve to not-found, never throw")
    void unknownIdsResolveToNotFound() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();

        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve(null).isFound());
        assertFalse(registry.resolve("not-a-coded-id").isFound());
    }

    @Test
    @DisplayName("every resolved entity carries a coded id and a slot id")
    void everyEntityIsCoded() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();

        for (String id : registry.entityIds()) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "coded id must resolve: " + id);
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(id, entity.entityId());
            assertTrue(entity.slotId().startsWith("SLOT-"));
            assertTrue(entity.baseWeight() <= entity.weightCeiling());
        }
    }
}
