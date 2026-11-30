package com.eneik.ontology;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for {@link OntologyRegistryValidator}.
 *
 * <p>Each test deliberately breaks one invariant and asserts that validation
 * reports an error. A validator that only accepts a well-formed registry is not
 * proven to reject a malformed one; these tests prove the rejection path.
 */
class OntologyRegistryValidatorFalsificationTest {

    private static List<OntologyRegistryValidator.Slot> validSlots() {
        List<OntologyRegistryValidator.Slot> slots = new ArrayList<>();
        for (int i = 0; i < OntologyRegistryValidator.EXPECTED_SLOT_COUNT; i++) {
            slots.add(new OntologyRegistryValidator.Slot(String.format("SLOT-%02d", i), "slot" + i));
        }
        return slots;
    }

    private static List<OntologyRegistryValidator.Entity> validEntities() {
        List<OntologyRegistryValidator.Entity> entities = new ArrayList<>();
        for (int i = 1; i <= OntologyRegistryValidator.EXPECTED_ENTITY_COUNT; i++) {
            String slot = String.format("SLOT-%02d", (i - 1) % OntologyRegistryValidator.EXPECTED_SLOT_COUNT);
            entities.add(new OntologyRegistryValidator.Entity(
                    String.format("ENT-%03d", i), "T1", 1.0, 1.5, slot));
        }
        return entities;
    }

    @Test
    void wellFormedRegistryIsAccepted() {
        OntologyRegistryValidator.Registry registry =
                new OntologyRegistryValidator.Registry(validSlots(), validEntities());
        OntologyRegistryValidator.Result result =
                OntologyRegistryValidator.validate(registry, Set.of());
        assertTrue(result.valid(), "well-formed registry must validate: " + result.errors());
    }

    @Test
    void missingEntityIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = validEntities();
        entities.remove(entities.size() - 1);
        OntologyRegistryValidator.Registry registry =
                new OntologyRegistryValidator.Registry(validSlots(), entities);
        OntologyRegistryValidator.Result result =
                OntologyRegistryValidator.validate(registry, Set.of());
        assertFalse(result.valid(), "registry missing an entity must be rejected");
    }

    @Test
    void duplicateEntityIdIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = validEntities();
        OntologyRegistryValidator.Entity first = entities.get(0);
        entities.set(1, new OntologyRegistryValidator.Entity(
                first.id(), first.tier(), first.baseWeight(), first.maxWeight(), first.slot()));
        OntologyRegistryValidator.Registry registry =
                new OntologyRegistryValidator.Registry(validSlots(), entities);
        OntologyRegistryValidator.Result result =
                OntologyRegistryValidator.validate(registry, Set.of());
        assertFalse(result.valid(), "duplicate entity id must be rejected");
    }

    @Test
    void malformedEntityIdIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = validEntities();
        OntologyRegistryValidator.Entity first = entities.get(0);
        entities.set(0, new OntologyRegistryValidator.Entity(
                "not-a-code", first.tier(), first.baseWeight(), first.maxWeight(), first.slot()));
        OntologyRegistryValidator.Registry registry =
                new OntologyRegistryValidator.Registry(validSlots(), entities);
        OntologyRegistryValidator.Result result =
                OntologyRegistryValidator.validate(registry, Set.of());
        assertFalse(result.valid(), "malformed entity id must be rejected");
    }

    @Test
    void tierWeightMismatchIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = validEntities();
        OntologyRegistryValidator.Entity first = entities.get(0);
        entities.set(0, new OntologyRegistryValidator.Entity(
                first.id(), "T1", 2.0, 1.5, first.slot()));
        OntologyRegistryValidator.Registry registry =
                new OntologyRegistryValidator.Registry(validSlots(), entities);
        OntologyRegistryValidator.Result result =
                OntologyRegistryValidator.validate(registry, Set.of());
        assertFalse(result.valid(), "base weight contradicting the tier table must be rejected");
    }

    @Test
    void blockedDigestMatchIsRejected() {
        OntologyRegistryValidator.Registry registry =
                new OntologyRegistryValidator.Registry(validSlots(), validEntities());
        String blockedDigest = OntologyRegistryValidator.sha256Hex("ENT-001");
        OntologyRegistryValidator.Result result =
                OntologyRegistryValidator.validate(registry, Set.of(blockedDigest));
        assertFalse(result.valid(), "a value hashing to a blocked digest must be rejected");
    }
}
