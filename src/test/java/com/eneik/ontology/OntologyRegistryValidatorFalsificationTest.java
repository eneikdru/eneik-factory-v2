package com.eneik.ontology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.ontology.OntologyRegistryValidator.Entity;
import com.eneik.ontology.OntologyRegistryValidator.Registry;
import com.eneik.ontology.OntologyRegistryValidator.Result;
import com.eneik.ontology.OntologyRegistryValidator.Slot;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for the ontology registry code validation.
 *
 * <p>Popper D008: each test injects a specific defect into an otherwise valid
 * registry and asserts the validator refuses it. A validator that only passes
 * a well-formed catalogue is not proven to validate anything.
 */
class OntologyRegistryValidatorFalsificationTest {

    @Test
    void wellFormedRegistryIsAccepted() {
        Result result = OntologyRegistryValidator.validate(validRegistry(), Set.of());
        assertTrue(result.valid(), "baseline registry must validate: " + result.errors());
    }

    @Test
    void malformedEntityCodeIsRejected() {
        Registry registry = replaceEntity(validRegistry(), 0, new Entity("ENT-1", "T1", 1.0, 1.5, "SLOT-00"));
        Result result = OntologyRegistryValidator.validate(registry, Set.of());
        assertFalse(result.valid(), "a code not of the form ENT-xxx must be rejected");
        assertTrue(containsError(result, "malformed entity id"), "errors: " + result.errors());
    }

    @Test
    void duplicateEntityCodeIsRejected() {
        Registry base = validRegistry();
        List<Entity> entities = new ArrayList<>(base.entities());
        entities.set(1, new Entity("ENT-001", "T2", 2.5, 4.0, "SLOT-01"));
        Result result = OntologyRegistryValidator.validate(new Registry(base.slots(), entities), Set.of());
        assertFalse(result.valid(), "a duplicate entity id must be rejected");
        assertTrue(containsError(result, "duplicate entity id: ENT-001"), "errors: " + result.errors());
    }

    @Test
    void missingEntityCodeIsRejected() {
        Registry base = validRegistry();
        List<Entity> entities = new ArrayList<>(base.entities());
        entities.remove(entities.size() - 1);
        Result result = OntologyRegistryValidator.validate(new Registry(base.slots(), entities), Set.of());
        assertFalse(result.valid(), "a missing entity id must be rejected");
        assertTrue(containsError(result, "expected 86 entities"), "errors: " + result.errors());
        assertTrue(containsError(result, "missing entity id: ENT-086"), "errors: " + result.errors());
    }

    @Test
    void tierWeightMismatchIsRejected() {
        Registry registry = replaceEntity(validRegistry(), 0, new Entity("ENT-001", "T1", 1.0, 2.0, "SLOT-00"));
        Result result = OntologyRegistryValidator.validate(registry, Set.of());
        assertFalse(result.valid(), "a T1 entity above its 1.5 ceiling must be rejected");
        assertTrue(containsError(result, "maxWeight 2.0 does not match tier T1"), "errors: " + result.errors());
    }

    @Test
    void unknownTierIsRejected() {
        Registry registry = replaceEntity(validRegistry(), 0, new Entity("ENT-001", "T9", 1.0, 1.5, "SLOT-00"));
        Result result = OntologyRegistryValidator.validate(registry, Set.of());
        assertFalse(result.valid(), "an unknown tier must be rejected");
        assertTrue(containsError(result, "unknown tier: T9"), "errors: " + result.errors());
    }

    @Test
    void unknownSlotReferenceIsRejected() {
        Registry registry = replaceEntity(validRegistry(), 0, new Entity("ENT-001", "T1", 1.0, 1.5, "SLOT-99"));
        Result result = OntologyRegistryValidator.validate(registry, Set.of());
        assertFalse(result.valid(), "a reference to an unknown slot must be rejected");
        assertTrue(containsError(result, "references unknown slot: SLOT-99"), "errors: " + result.errors());
    }

    @Test
    void blockedDigestMatchIsRejected() {
        String blockedValue = "SLOT-00";
        Set<String> blocked = Set.of(OntologyRegistryValidator.sha256Hex(blockedValue));
        Result result = OntologyRegistryValidator.validate(validRegistry(), blocked);
        assertFalse(result.valid(), "a value hashing to a blocked digest must be rejected");
        assertTrue(containsError(result, "blocked digest match"), "errors: " + result.errors());
    }

    @Test
    void emptyBlockedDigestSetDoesNotReject() {
        Result result = OntologyRegistryValidator.validate(validRegistry(), Set.of());
        assertTrue(result.valid(), "an empty blocked set must not reject a valid registry");
    }

    @Test
    void sha256HelperMatchesKnownVector() {
        assertEquals(
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                OntologyRegistryValidator.sha256Hex(""),
                "SHA-256 of the empty string is a fixed known vector");
    }

    private static boolean containsError(Result result, String fragment) {
        for (String error : result.errors()) {
            if (error.contains(fragment)) {
                return true;
            }
        }
        return false;
    }

    private static Registry replaceEntity(Registry base, int index, Entity replacement) {
        List<Entity> entities = new ArrayList<>(base.entities());
        entities.set(index, replacement);
        return new Registry(base.slots(), entities);
    }

    private static Registry validRegistry() {
        List<Slot> slots = new ArrayList<>();
        for (int i = 0; i < OntologyRegistryValidator.EXPECTED_SLOT_COUNT; i++) {
            slots.add(new Slot(String.format("SLOT-%02d", i), "slot-" + i));
        }
        List<Entity> entities = new ArrayList<>();
        for (int i = 1; i <= OntologyRegistryValidator.EXPECTED_ENTITY_COUNT; i++) {
            String id = String.format("ENT-%03d", i);
            String slot = String.format("SLOT-%02d", (i - 1) % OntologyRegistryValidator.EXPECTED_SLOT_COUNT);
            if (i <= 30) {
                entities.add(new Entity(id, "T1", 1.0, 1.5, slot));
            } else if (i <= 60) {
                entities.add(new Entity(id, "T2", 2.5, 4.0, slot));
            } else {
                entities.add(new Entity(id, "T3", 5.0, 8.0, slot));
            }
        }
        return new Registry(slots, entities);
    }
}
