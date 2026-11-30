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
 * <p>Each test injects a specific malformation and asserts the validator
 * reports it. A validator that only passes a well-formed registry has not been
 * shown to reject anything (Popper D008).
 */
class OntologyRegistryValidatorFalsificationTest {

    private static final String INJECTED_TOKEN = "zzq-fixture-blocked-token-7f3a";

    @Test
    void wellFormedRegistryIsValid() {
        OntologyRegistryValidator.Result result =
                OntologyRegistryValidator.validate(validRegistry(), Set.of());

        assertTrue(result.valid(), () -> "expected valid registry, got errors: " + result.errors());
    }

    @Test
    void blockedDigestIsRejected() {
        String digest = OntologyRegistryValidator.sha256Hex(INJECTED_TOKEN);
        OntologyRegistryValidator.Registry registry = new OntologyRegistryValidator.Registry(
                List.of(new OntologyRegistryValidator.Slot("SLOT-00", INJECTED_TOKEN)),
                validEntities());

        OntologyRegistryValidator.Result result =
                OntologyRegistryValidator.validate(registry, Set.of(digest));

        assertFalse(result.valid(), "a registry containing a blocked value must be rejected");
        assertTrue(
                result.errors().stream().anyMatch(e -> e.contains(digest)),
                () -> "error must name the offending digest, got: " + result.errors());
        assertFalse(
                result.errors().stream().anyMatch(e -> e.contains(INJECTED_TOKEN)),
                "error must never echo the plaintext value");
    }

    @Test
    void malformedEntityCodeIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = new ArrayList<>(validEntities());
        entities.set(0, new OntologyRegistryValidator.Entity("ENT-1", "T1", 1.0, 1.5, "SLOT-00"));

        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(
                new OntologyRegistryValidator.Registry(validSlots(), entities), Set.of());

        assertFalse(result.valid(), "a malformed entity code must be rejected");
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("malformed entity id")));
    }

    @Test
    void duplicateEntityCodeIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = new ArrayList<>(validEntities());
        entities.set(1, entities.get(0));

        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(
                new OntologyRegistryValidator.Registry(validSlots(), entities), Set.of());

        assertFalse(result.valid(), "a duplicate entity code must be rejected");
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("duplicate entity id")));
    }

    @Test
    void missingEntityIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = new ArrayList<>(validEntities());
        entities.remove(entities.size() - 1);

        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(
                new OntologyRegistryValidator.Registry(validSlots(), entities), Set.of());

        assertFalse(result.valid(), "a missing entity must be rejected");
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("missing entity id")));
    }

    @Test
    void tierWeightMismatchIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = new ArrayList<>(validEntities());
        entities.set(0, new OntologyRegistryValidator.Entity("ENT-001", "T1", 2.5, 1.5, "SLOT-00"));

        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(
                new OntologyRegistryValidator.Registry(validSlots(), entities), Set.of());

        assertFalse(result.valid(), "a baseWeight that contradicts the tier must be rejected");
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("baseWeight")));
    }

    @Test
    void unknownSlotReferenceIsRejected() {
        List<OntologyRegistryValidator.Entity> entities = new ArrayList<>(validEntities());
        entities.set(0, new OntologyRegistryValidator.Entity("ENT-001", "T1", 1.0, 1.5, "SLOT-99"));

        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(
                new OntologyRegistryValidator.Registry(validSlots(), entities), Set.of());

        assertFalse(result.valid(), "an entity referencing an unknown slot must be rejected");
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("unknown slot")));
    }

    @Test
    void sha256HexIsDeterministic() {
        assertEquals(
                OntologyRegistryValidator.sha256Hex(INJECTED_TOKEN),
                OntologyRegistryValidator.sha256Hex(INJECTED_TOKEN));
        assertEquals(64, OntologyRegistryValidator.sha256Hex(INJECTED_TOKEN).length());
    }

    // ------------------------------------------------------------------
    // fixtures
    // ------------------------------------------------------------------

    private static List<OntologyRegistryValidator.Slot> validSlots() {
        List<OntologyRegistryValidator.Slot> slots = new ArrayList<>();
        for (int i = 0; i < OntologyRegistryValidator.EXPECTED_SLOT_COUNT; i++) {
            slots.add(new OntologyRegistryValidator.Slot(String.format("SLOT-%02d", i), "slot-" + i));
        }
        return slots;
    }

    private static List<OntologyRegistryValidator.Entity> validEntities() {
        List<OntologyRegistryValidator.Entity> entities = new ArrayList<>();
        for (int i = 1; i <= OntologyRegistryValidator.EXPECTED_ENTITY_COUNT; i++) {
            String id = String.format("ENT-%03d", i);
            String slot = String.format("SLOT-%02d", (i - 1) % OntologyRegistryValidator.EXPECTED_SLOT_COUNT);
            if (i <= 30) {
                entities.add(new OntologyRegistryValidator.Entity(id, "T1", 1.0, 1.5, slot));
            } else if (i <= 60) {
                entities.add(new OntologyRegistryValidator.Entity(id, "T2", 2.5, 4.0, slot));
            } else {
                entities.add(new OntologyRegistryValidator.Entity(id, "T3", 5.0, 8.0, slot));
            }
        }
        return entities;
    }

    private static OntologyRegistryValidator.Registry validRegistry() {
        return new OntologyRegistryValidator.Registry(validSlots(), validEntities());
    }
}
