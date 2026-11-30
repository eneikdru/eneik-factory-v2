package com.eneik.ontology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for {@link OntologyRegistryValidator}.
 *
 * <p>Each test injects a specific defect and asserts the validator reports it.
 * A validator that only passes on a clean registry is not evidence that it
 * rejects a malformed one (BARCAN-TAG-06, Popper D008).
 */
class OntologyRegistryValidatorTest {

    private static final int ENTITY_COUNT = OntologyRegistryValidator.EXPECTED_ENTITY_COUNT;
    private static final int SLOT_COUNT = OntologyRegistryValidator.EXPECTED_SLOT_COUNT;

    private static List<OntologyRegistryValidator.Slot> validSlots() {
        List<OntologyRegistryValidator.Slot> slots = new ArrayList<>();
        for (int i = 0; i < SLOT_COUNT; i++) {
            slots.add(new OntologyRegistryValidator.Slot(String.format("SLOT-%02d", i), "slot-" + i));
        }
        return slots;
    }

    private static List<OntologyRegistryValidator.Entity> validEntities() {
        List<OntologyRegistryValidator.Entity> entities = new ArrayList<>();
        for (int i = 1; i <= ENTITY_COUNT; i++) {
            String id = String.format("ENT-%03d", i);
            String slot = String.format("SLOT-%02d", (i - 1) % SLOT_COUNT);
            String tier;
            double base;
            double max;
            if (i <= ENTITY_COUNT / 3) {
                tier = "T3";
                base = 5.0;
                max = 8.0;
            } else if (i <= (ENTITY_COUNT / 3) * 2) {
                tier = "T2";
                base = 2.5;
                max = 4.0;
            } else {
                tier = "T1";
                base = 1.0;
                max = 1.5;
            }
            entities.add(new OntologyRegistryValidator.Entity(id, tier, base, max, slot));
        }
        return entities;
    }

    private static OntologyRegistryValidator.Registry validRegistry() {
        return new OntologyRegistryValidator.Registry(validSlots(), validEntities());
    }

    @Test
    void cleanRegistryIsValid() {
        OntologyRegistryValidator.Result result =
                OntologyRegistryValidator.validate(validRegistry(), Set.of());
        assertTrue(result.valid(), () -> "expected valid registry, got errors: " + result.errors());
    }

    @Test
    void missingEntityIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = validEntities();
        entities.remove(entities.size() - 1);
        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(
                new OntologyRegistryValidator.Registry(validSlots(), entities), Set.of());
        assertFalse(result.valid(), "a registry with 85 entities must be rejected");
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("expected " + ENTITY_COUNT)),
                () -> "expected entity-count error, got: " + result.errors());
    }

    @Test
    void malformedEntityIdIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = validEntities();
        OntologyRegistryValidator.Entity original = entities.get(0);
        entities.set(0, new OntologyRegistryValidator.Entity(
                "NOT-A-CODE", original.tier(), original.baseWeight(), original.maxWeight(), original.slot()));
        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(
                new OntologyRegistryValidator.Registry(validSlots(), entities), Set.of());
        assertFalse(result.valid(), "a free-text entity id must be rejected");
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("malformed entity id")),
                () -> "expected malformed-id error, got: " + result.errors());
    }

    @Test
    void tierWeightMismatchIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = validEntities();
        OntologyRegistryValidator.Entity original = entities.get(0);
        entities.set(0, new OntologyRegistryValidator.Entity(
                original.id(), original.tier(), original.baseWeight(), 99.0, original.slot()));
        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(
                new OntologyRegistryValidator.Registry(validSlots(), entities), Set.of());
        assertFalse(result.valid(), "a maxWeight that contradicts the tier table must be rejected");
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("maxWeight")),
                () -> "expected maxWeight error, got: " + result.errors());
    }

    @Test
    void unknownSlotReferenceIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = validEntities();
        OntologyRegistryValidator.Entity original = entities.get(0);
        entities.set(0, new OntologyRegistryValidator.Entity(
                original.id(), original.tier(), original.baseWeight(), original.maxWeight(), "SLOT-99"));
        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(
                new OntologyRegistryValidator.Registry(validSlots(), entities), Set.of());
        assertFalse(result.valid(), "an entity bound to an unknown slot must be rejected");
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("unknown slot")),
                () -> "expected unknown-slot error, got: " + result.errors());
    }

    @Test
    void blockedDigestMatchIsRejected() {
        OntologyRegistryValidator.Registry registry = validRegistry();
        String blockedValue = registry.entities().get(0).id();
        String digest = OntologyRegistryValidator.sha256Hex(blockedValue);

        OntologyRegistryValidator.Result result =
                OntologyRegistryValidator.validate(registry, Set.of(digest));

        assertFalse(result.valid(), "a value whose digest is blocked must be rejected");
        assertTrue(result.errors().stream().anyMatch(e -> e.contains(digest)),
                () -> "expected blocked-digest error naming the digest, got: " + result.errors());
    }

    @Test
    void sha256HexIsStableAndLowercase() {
        String digest = OntologyRegistryValidator.sha256Hex("ENT-001");
        assertEquals(64, digest.length(), "SHA-256 hex digest must be 64 characters");
        assertEquals(digest.toLowerCase(), digest, "digest must be lowercase hex");
        assertEquals(digest, OntologyRegistryValidator.sha256Hex("ENT-001"),
                "hashing the same value twice must yield the same digest");
    }
}
