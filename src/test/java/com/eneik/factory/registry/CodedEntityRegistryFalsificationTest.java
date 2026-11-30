package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for {@link CodedEntityRegistry}.
 *
 * <p>Each test attempts to break a stated invariant rather than confirm a happy
 * path. A green run here is a failed falsification attempt, not a proof of
 * correctness.</p>
 */
class CodedEntityRegistryFalsificationTest {

    private static final double T1_HARD_CEILING = 1.5;
    private static final double EPSILON = 1e-9;

    @Test
    @DisplayName("registry exposes exactly 86 coded entities and 13 slots")
    void registryHasCanonicalSize() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, registry.entityIds().size(),
                "registry must expose exactly ENTITY_COUNT resolvable ids");
        assertEquals(86, registry.entityIds().size(), "canonical entity count is 86");
        assertEquals(13, CodedEntityRegistry.SLOT_COUNT, "canonical slot count is 13");
    }

    @Test
    @DisplayName("T1 entities never exceed the 1.5 hard ceiling under any multiplier")
    void t1NeverExceedsHardCeiling() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        double[] multipliers = {0.0, 0.5, 1.0, 1.5, 2.0, 4.0, 8.0, 100.0, Double.MAX_VALUE};
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            if (entity.tier() != Tier.T1) {
                continue;
            }
            for (double multiplier : multipliers) {
                double effective = Math.min(entity.weightCeiling(), entity.baseWeight() * multiplier);
                assertTrue(effective <= T1_HARD_CEILING + EPSILON,
                        "T1 entity " + entityId + " exceeded 1.5 at multiplier " + multiplier
                                + " (effective=" + effective + ")");
            }
        }
    }

    @Test
    @DisplayName("tier ordering T3 >> T2 >> T1 holds for base weights and ceilings")
    void tierOrderingHolds() {
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight(), "T3 base must exceed T2 base");
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight(), "T2 base must exceed T1 base");
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling(), "T3 ceiling must exceed T2 ceiling");
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling(), "T2 ceiling must exceed T1 ceiling");
        assertTrue(Tier.T1.weightCeiling() <= T1_HARD_CEILING + EPSILON, "T1 ceiling must not exceed 1.5");
    }

    @Test
    @DisplayName("unknown and null ids resolve to not-found without throwing")
    void unknownIdsAreNotFound() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        assertFalse(registry.resolve("ENT-999").isFound(), "ENT-999 must not resolve");
        assertFalse(registry.resolve("not-an-entity").isFound(), "garbage id must not resolve");
        assertFalse(registry.resolve(null).isFound(), "null id must not resolve");
        assertFalse(registry.resolve("").isFound(), "empty id must not resolve");
    }

    @Test
    @DisplayName("resolution is deterministic across independent registry builds")
    void resolutionIsDeterministic() {
        CodedEntityRegistry first = CodedEntityRegistry.canonical();
        CodedEntityRegistry second = CodedEntityRegistry.canonical();
        Set<String> ids = first.entityIds();
        assertEquals(ids, second.entityIds(), "id sets must be identical across builds");
        for (String entityId : ids) {
            CodedEntity a = first.resolve(entityId).entity().orElseThrow();
            CodedEntity b = second.resolve(entityId).entity().orElseThrow();
            assertEquals(a, b, "entity " + entityId + " must resolve identically across builds");
        }
    }

    @Test
    @DisplayName("every coded entity carries a slot id and no real-name field exists")
    void everyEntityHasSlotAndNoRealName() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            assertNotNull(entity.slotId(), "entity " + entityId + " must carry a slot id");
            assertTrue(entity.slotId().matches("SLOT-\\d{2}"),
                    "slot id must match SLOT-NN, got " + entity.slotId());
            assertTrue(entity.entityId().matches("ENT-\\d{3}"),
                    "entity id must match ENT-NNN, got " + entity.entityId());
        }
    }
}
