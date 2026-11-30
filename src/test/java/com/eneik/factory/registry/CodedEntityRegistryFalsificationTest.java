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
 * <p>Attacks the registry with unknown, malformed and null identifiers, and
 * proves that every resolved entity carries a weight at or below its tier
 * ceiling and that tier ordering is preserved across the whole registry.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    @DisplayName("Registry exposes exactly the declared entity count")
    void registryExposesDeclaredEntityCount() {
        assertEquals(CodedEntityRegistry.ENTITY_COUNT, registry.entityIds().size());
    }

    @Test
    @DisplayName("Null identifier resolves to not-found, never throws")
    void nullIdentifierResolvesToNotFound() {
        EntityResolution resolution = registry.resolve(null);
        assertNotNull(resolution);
        assertFalse(resolution.isFound());
        assertFalse(resolution.entity().isPresent());
    }

    @Test
    @DisplayName("Malformed and unknown identifiers resolve to not-found")
    void malformedIdentifiersResolveToNotFound() {
        String[] malformed = {"", "ENT-", "ENT-000", "ENT-087", "ENT-999", "ent-001", "ENT-1", "ENT-001 ", " ENT-001", "SLOT-00"};
        for (String id : malformed) {
            EntityResolution resolution = registry.resolve(id);
            assertFalse(resolution.isFound(), "Malformed id must not resolve: '" + id + "'");
        }
    }

    @Test
    @DisplayName("Every resolved entity weight is at or below its tier ceiling")
    void everyEntityWeightIsWithinCeiling() {
        Set<String> ids = registry.entityIds();
        for (String id : ids) {
            EntityResolution resolution = registry.resolve(id);
            assertTrue(resolution.isFound(), "Known id must resolve: " + id);
            CodedEntity entity = resolution.entity().orElseThrow();
            assertTrue(entity.baseWeight() <= entity.weightCeiling(),
                    "Entity " + id + " base weight exceeds ceiling");
            assertTrue(entity.weightCeiling() <= entity.tier().weightCeiling(),
                    "Entity " + id + " ceiling exceeds its tier ceiling");
        }
    }

    @Test
    @DisplayName("Tier ceilings preserve T3 > T2 > T1 order")
    void tierCeilingsPreserveOrder() {
        assertTrue(Tier.T3.weightCeiling() > Tier.T2.weightCeiling());
        assertTrue(Tier.T2.weightCeiling() > Tier.T1.weightCeiling());
        assertTrue(Tier.T3.baseWeight() > Tier.T2.baseWeight());
        assertTrue(Tier.T2.baseWeight() > Tier.T1.baseWeight());
    }

    @Test
    @DisplayName("Resolution is deterministic across repeated lookups")
    void resolutionIsDeterministic() {
        for (String id : registry.entityIds()) {
            CodedEntity first = registry.resolve(id).entity().orElseThrow();
            CodedEntity second = registry.resolve(id).entity().orElseThrow();
            assertEquals(first, second, "Non-deterministic resolution for " + id);
        }
    }

    @Test
    @DisplayName("Registry contains no real-name field: only coded identifiers are exposed")
    void registryExposesOnlyCodedIdentifiers() {
        for (String id : registry.entityIds()) {
            assertTrue(id.matches("ENT-\\d{3}"), "Unexpected identifier format: " + id);
            CodedEntity entity = registry.resolve(id).entity().orElseThrow();
            assertTrue(entity.slotId().matches("SLOT-\\d{2}"), "Unexpected slot format: " + entity.slotId());
        }
    }
}
