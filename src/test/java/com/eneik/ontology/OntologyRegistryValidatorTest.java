package com.eneik.ontology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for the ontology registry code validation.
 *
 * <p>Each test injects a malformed catalogue and asserts the validator rejects it. A validator that only
 * passes a well-formed catalogue has not been shown to reject anything (BARCAN-TAG-06, Popper D008).
 */
class OntologyRegistryValidatorTest {

    private static final String INJECTED_TOKEN = "Zq7SyntheticLeakToken";

    private static List<OntologyRegistryValidator.Slot> validSlots() {
        List<OntologyRegistryValidator.Slot> slots = new ArrayList<>();
        for (int i = 0; i < OntologyRegistryValidator.EXPECTED_SLOT_COUNT; i++) {
            slots.add(new OntologyRegistryValidator.Slot(String.format("SLOT-%02d", i), "slot"));
        }
        return slots;
    }

    private static List<OntologyRegistryValidator.Entity> validEntities() {
        List<OntologyRegistryValidator.Entity> entities = new ArrayList<>();
        for (int i = 1; i <= OntologyRegistryValidator.EXPECTED_ENTITY_COUNT; i++) {
            String id = String.format("ENT-%03d", i);
            String slot = String.format("SLOT-%02d", i % OntologyRegistryValidator.EXPECTED_SLOT_COUNT);
            entities.add(new OntologyRegistryValidator.Entity(id, "T1", 1.0, 1.5, slot));
        }
        return entities;
    }

    private static OntologyRegistryValidator.Registry validRegistry() {
        return new OntologyRegistryValidator.Registry(validSlots(), validEntities());
    }

    @Test
    void wellFormedRegistryPasses() {
        OntologyRegistryValidator.Result result =
                OntologyRegistryValidator.validate(validRegistry(), Set.of());
        assertTrue(result.valid(), () -> "expected valid but got: " + result.errors());
    }

    @Test
    void malformedEntityCodeIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = validEntities();
        entities.set(0, new OntologyRegistryValidator.Entity("NOT-A-CODE", "T1", 1.0, 1.5, "SLOT-00"));
        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(
                new OntologyRegistryValidator.Registry(validSlots(), entities), Set.of());
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("malformed entity id")),
                () -> "expected malformed entity id error, got: " + result.errors());
    }

    @Test
    void duplicateEntityCodeIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = validEntities();
        entities.set(1, entities.get(0));
        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(
                new OntologyRegistryValidator.Registry(validSlots(), entities), Set.of());
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("duplicate entity id")),
                () -> "expected duplicate entity id error, got: " + result.errors());
    }

    @Test
    void tierWeightDriftIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = validEntities();
        entities.set(0, new OntologyRegistryValidator.Entity("ENT-001", "T1", 1.0, 2.0, "SLOT-00"));
        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(
                new OntologyRegistryValidator.Registry(validSlots(), entities), Set.of());
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("maxWeight")),
                () -> "expected maxWeight error, got: " + result.errors());
    }

    @Test
    void unknownSlotReferenceIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = validEntities();
        entities.set(0, new OntologyRegistryValidator.Entity("ENT-001", "T1", 1.0, 1.5, "SLOT-99"));
        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(
                new OntologyRegistryValidator.Registry(validSlots(), entities), Set.of());
        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("unknown slot")),
                () -> "expected unknown slot error, got: " + result.errors());
    }

    @Test
    void blockedDigestInRegistryIsRejected() {
        Set<String> blocked = new HashSet<>();
        blocked.add(OntologyRegistryValidator.sha256Hex(INJECTED_TOKEN));

        List<OntologyRegistryValidator.Slot> slots = validSlots();
        slots.set(0, new OntologyRegistryValidator.Slot("SLOT-00", INJECTED_TOKEN));

        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(
                new OntologyRegistryValidator.Registry(slots, validEntities()), blocked);

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("blocked digest match")),
                () -> "expected blocked digest error, got: " + result.errors());
    }

    @Test
    void sha256HexIsStable() {
        assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                OntologyRegistryValidator.sha256Hex("abc"));
    }
}
