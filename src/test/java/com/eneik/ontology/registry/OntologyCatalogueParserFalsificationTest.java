package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for {@link OntologyCatalogueParser}.
 *
 * <p>Each test injects a malformed catalogue and asserts that parsing fails
 * deterministically. A parser that silently accepts a malformed catalogue is
 * the defect these tests exist to catch.
 */
class OntologyCatalogueParserFalsificationTest {

    private final OntologyCatalogueParser parser = new OntologyCatalogueParser();

    private static InputStream json(String body) {
        return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void rejectsMalformedJson() {
        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(json("{ not json")));
        assertNotNull(failure.getMessage());
    }

    @Test
    void rejectsCatalogueWithoutEntitiesArray() {
        assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(json("{\"other\": []}")));
    }

    @Test
    void rejectsEntryWithoutCode() {
        String body = "{\"entities\": [{\"slot\": \"SLOT-01\", \"base_weight\": 1.0, \"max_weight\": 1.5}]}";
        assertThrows(OntologyIngestionException.class, () -> parser.parse(json(body)));
    }

    @Test
    void rejectsCodeThatIsNotEntForm() {
        String body = "{\"entities\": [{\"code\": \"not-a-code\", \"slot\": \"SLOT-01\", "
                + "\"base_weight\": 1.0, \"max_weight\": 1.5}]}";
        assertThrows(OntologyIngestionException.class, () -> parser.parse(json(body)));
    }

    @Test
    void rejectsDuplicateCode() {
        String body = "{\"entities\": ["
                + "{\"code\": \"ENT-001\", \"slot\": \"SLOT-01\", \"base_weight\": 1.0, \"max_weight\": 1.5},"
                + "{\"code\": \"ENT-001\", \"slot\": \"SLOT-02\", \"base_weight\": 2.5, \"max_weight\": 4.0}"
                + "]}";
        assertThrows(OntologyIngestionException.class, () -> parser.parse(json(body)));
    }

    @Test
    void rejectsSlotThatIsNotSlotForm() {
        String body = "{\"entities\": [{\"code\": \"ENT-001\", \"slot\": \"bad-slot\", "
                + "\"base_weight\": 1.0, \"max_weight\": 1.5}]}";
        assertThrows(OntologyIngestionException.class, () -> parser.parse(json(body)));
    }

    @Test
    void rejectsNonNumericWeight() {
        String body = "{\"entities\": [{\"code\": \"ENT-001\", \"slot\": \"SLOT-01\", "
                + "\"base_weight\": \"heavy\", \"max_weight\": 1.5}]}";
        assertThrows(OntologyIngestionException.class, () -> parser.parse(json(body)));
    }

    @Test
    void rejectsMaxWeightBelowBaseWeight() {
        String body = "{\"entities\": [{\"code\": \"ENT-001\", \"slot\": \"SLOT-01\", "
                + "\"base_weight\": 5.0, \"max_weight\": 1.5}]}";
        assertThrows(OntologyIngestionException.class, () -> parser.parse(json(body)));
    }

    @Test
    void acceptsWellFormedCatalogue() {
        String body = "{\"entities\": [{\"code\": \"ENT-001\", \"slot\": \"SLOT-01\", "
                + "\"base_weight\": 1.0, \"max_weight\": 1.5}]}";
        OntologyRegistry registry = parser.parse(json(body));
        assertNotNull(registry);
        assertTrue(registry.byCode("ENT-001") != null, "well-formed entry must be retrievable by code");
        assertEquals(1, registry.bySlot("SLOT-01").size());
    }
}
