package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry's code validation.
 *
 * <p>These tests deliberately feed malformed, boundary and adversarial codes to
 * {@link CodedEntityRegistry#resolve(String)} and assert that the registry never
 * silently accepts an invalid code and never throws for an unknown one. A green
 * run here is a failed attempt to falsify the validation contract, not a proof
 * of correctness.
 */
class CodedEntityRegistryFalsificationTest {

    private final CodedEntityRegistry registry = CodedEntityRegistry.canonical();

    @Test
    void rejectsCodesWithWrongPrefix() {
        assertFalse(registry.resolve("ENTX-001").isFound());
        assertFalse(registry.resolve("ent-001").isFound());
        assertFalse(registry.resolve("ENTITY-001").isFound());
    }

    @Test
    void rejectsCodesWithWrongDigitWidth() {
        assertFalse(registry.resolve("ENT-1").isFound());
        assertFalse(registry.resolve("ENT-01").isFound());
        assertFalse(registry.resolve("ENT-0001").isFound());
        assertFalse(registry.resolve("ENT-00001").isFound());
    }

    @Test
    void rejectsCodesOutsideTheDeclaredRange() {
        assertFalse(registry.resolve("ENT-000").isFound());
        assertFalse(registry.resolve("ENT-087").isFound());
        assertFalse(registry.resolve("ENT-999").isFound());
    }

    @Test
    void rejectsCodesWithInjectedWhitespaceOrControlCharacters() {
        assertFalse(registry.resolve(" ENT-001").isFound());
        assertFalse(registry.resolve("ENT-001 ").isFound());
        assertFalse(registry.resolve("ENT-\t001").isFound());
        assertFalse(registry.resolve("ENT-001\n").isFound());
        assertFalse(registry.resolve("ENT-00\u00001").isFound());
    }

    @Test
    void rejectsEmptyAndNullCodesWithoutThrowing() {
        assertFalse(registry.resolve("").isFound());
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void acceptsEveryDeclaredCodeAndRejectsEveryNeighbour() {
        Set<String> declared = registry.entityIds();
        assertEquals(86, declared.size());
        for (String code : declared) {
            EntityResolution resolution = registry.resolve(code);
            assertTrue(resolution.isFound(), "declared code must resolve: " + code);
            CodedEntity entity = resolution.entity().orElseThrow();
            assertEquals(code, entity.entityId());
            assertNotNull(entity.tier());
            assertTrue(entity.baseWeight() > 0.0, "base weight must be positive for " + code);
            assertTrue(
                    entity.weightCeiling() >= entity.baseWeight(),
                    "ceiling must not be below base for " + code);
        }

        Set<String> neighbours = new TreeSet<>();
        for (int i = 0; i <= 87; i++) {
            neighbours.add(String.format("ENT-%03d", i));
        }
        neighbours.removeAll(declared);
        for (String neighbour : neighbours) {
            assertFalse(registry.resolve(neighbour).isFound(), "undeclared code must not resolve: " + neighbour);
        }
    }

    @Test
    void tierCeilingsAreNeverExceededByDeclaredBaseWeights() {
        for (String code : registry.entityIds()) {
            CodedEntity entity = registry.resolve(code).entity().orElseThrow();
            assertTrue(
                    entity.baseWeight() <= entity.weightCeiling(),
                    "base weight exceeds ceiling for " + code);
            if (entity.tier() == Tier.T1) {
                assertTrue(
                        entity.weightCeiling() <= 1.5,
                        "T1 hard ceiling of 1.5 violated for " + code);
            }
        }
    }

    @Test
    void resolutionIsImmutableAndRepeatable() {
        EntityResolution first = registry.resolve("ENT-001");
        EntityResolution second = registry.resolve("ENT-001");
        assertEquals(first, second);
        assertThrows(
                UnsupportedOperationException.class,
                () -> registry.entityIds().add("ENT-999"));
    }
}
