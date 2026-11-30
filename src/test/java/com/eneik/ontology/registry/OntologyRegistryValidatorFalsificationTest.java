package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.ontology.OntologyRegistryValidator;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the code-only registry validation path.
 *
 * <p>Each test deliberately injects a defect and asserts the validator refuses
 * it. A validator that only passes on clean input has not been shown to guard
 * anything (BARCAN-TAG-06, Popper D008).
 */
class OntologyRegistryValidatorFalsificationTest {

    private static List<OntologyRegistryValidator.Slot> slots() {
        List<OntologyRegistryValidator.Slot> slots = new ArrayList<>();
        for (int i = 0; i < OntologyRegistryValidator.EXPECTED_SLOT_COUNT; i++) {
            slots.add(new OntologyRegistryValidator.Slot(String.format("SLOT-%02d", i), "slot"));
        }
        return slots;
    }

    private static List<OntologyRegistryValidator.Entity> entities() {
        List<OntologyRegistryValidator.Entity> entities = new ArrayList<>();
        for (int i = 1; i <= OntologyRegistryValidator.EXPECTED_ENTITY_COUNT; i++) {
            entities.add(new OntologyRegistryValidator.Entity(
                    String.format("ENT-%03d", i), "T1", 1.0d, 1.5d, "SLOT-00"));
        }
        return entities;
    }

    @Test
    void cleanRegistryValidates() {
        OntologyRegistryValidator.Registry registry =
                new OntologyRegistryValidator.Registry(slots(), entities());
        assertTrue(OntologyRegistryValidator.validate(registry, Set.of()).valid());
    }

    @Test
    void rejectsFreeTextInCodedField() {
        List<OntologyRegistryValidator.Entity> broken = entities();
        broken.set(0, new OntologyRegistryValidator.Entity(
                "ENT-001", "T1", 1.0d, 1.5d, "Slot Zero"));
        OntologyRegistryValidator.Registry registry =
                new OntologyRegistryValidator.Registry(slots(), broken);

        OntologyRegistryValidator.Result result =
                OntologyRegistryValidator.validate(registry, Set.of());

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("unknown slot")));
    }

    @Test
    void rejectsTierWeightMismatch() {
        List<OntologyRegistryValidator.Entity> broken = entities();
        broken.set(0, new OntologyRegistryValidator.Entity(
                "ENT-001", "T1", 5.0d, 8.0d, "SLOT-00"));
        OntologyRegistryValidator.Registry registry =
                new OntologyRegistryValidator.Registry(slots(), broken);

        OntologyRegistryValidator.Result result =
                OntologyRegistryValidator.validate(registry, Set.of());

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("baseWeight")));
    }

    @Test
    void rejectsMissingEntity() {
        List<OntologyRegistryValidator.Entity> broken = entities();
        broken.remove(broken.size() - 1);
        OntologyRegistryValidator.Registry registry =
                new OntologyRegistryValidator.Registry(slots(), broken);

        OntologyRegistryValidator.Result result =
                OntologyRegistryValidator.validate(registry, Set.of());

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("expected 86 entities")));
    }

    @Test
    void rejectsBlockedDigestWithoutEchoingPlaintext() {
        String injected = "injected-blocked-token";
        String digest = OntologyRegistryValidator.sha256Hex(injected);

        List<OntologyRegistryValidator.Slot> brokenSlots = slots();
        brokenSlots.set(0, new OntologyRegistryValidator.Slot("SLOT-00", injected));
        OntologyRegistryValidator.Registry registry =
                new OntologyRegistryValidator.Registry(brokenSlots, entities());

        OntologyRegistryValidator.Result result =
                OntologyRegistryValidator.validate(registry, Set.of(digest));

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains(digest)));
        assertTrue(result.errors().stream().noneMatch(e -> e.contains(injected)));
    }

    @Test
    void sha256HexIsStableAndLowercase() {
        assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                OntologyRegistryValidator.sha256Hex("abc"));
    }
}
