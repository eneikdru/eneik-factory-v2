package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for ontology catalogue code validation.
 *
 * <p>Each test feeds a deliberately malformed catalogue and asserts the parser
 * refuses it. A parser that only accepts well-formed input is not proven to
 * validate anything; it is only proven to be permissive.
 */
class OntologyRegistryFalsificationTest {

    private final OntologyCatalogueParser parser = new OntologyCatalogueParser();

    @Test
    void rejectsCatalogueWithDuplicateCode() {
        String json = catalogue(
                entity("T1", "DUP_CODE", "slot-a"),
                entity("T2", "DUP_CODE", "slot-b"));

        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(stream(json)));

        assertNotNull(failure.getMessage());
        assertTrue(failure.getMessage().toLowerCase().contains("duplicate"),
                "failure must name the duplicate-code reason, was: " + failure.getMessage());
    }

    @Test
    void rejectsCatalogueWithBlankCode() {
        String json = catalogue(entity("T1", "", "slot-a"));

        assertThrows(OntologyIngestionException.class, () -> parser.parse(stream(json)));
    }

    @Test
    void rejectsCatalogueWithUnknownTier() {
        String json = catalogue(entity("T9", "CODE_A", "slot-a"));

        assertThrows(OntologyIngestionException.class, () -> parser.parse(stream(json)));
    }

    @Test
    void acceptsWellFormedCatalogueAndIndexesByCode() {
        String json = catalogue(
                entity("T1", "CODE_A", "slot-a"),
                entity("T2", "CODE_B", "slot-b"));

        OntologyRegistry registry = parser.parse(stream(json));

        assertNotNull(registry.byCode("CODE_A"));
        assertNotNull(registry.byCode("CODE_B"));
        assertEquals(1, registry.bySlot("slot-a").size());
        assertEquals(1, registry.bySlot("slot-b").size());
    }

    private static String catalogue(String... entities) {
        return "{\"entities\": [" + String.join(",", entities) + "]}";
    }

    private static String entity(String tier, String code, String slot) {
        return "{\"tier\": \"" + tier + "\", \"code\": \"" + code
                + "\", \"slot\": \"" + slot + "\", \"name\": \"Fixture\"}";
    }

    private static ByteArrayInputStream stream(String json) {
        return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
    }
}
