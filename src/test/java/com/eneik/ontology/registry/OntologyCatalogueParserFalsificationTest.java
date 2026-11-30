package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for {@link OntologyCatalogueParser}.
 *
 * <p>Each test deliberately feeds a malformed catalogue and asserts that the
 * parser refuses it. A parser that only passes on well-formed input is not
 * proven to reject bad input; these tests prove the rejection path.
 */
class OntologyCatalogueParserFalsificationTest {

    private final OntologyCatalogueParser parser = new OntologyCatalogueParser();

    private static ByteArrayInputStream stream(String json) {
        return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void rejectsMalformedJson() {
        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(stream("{ not json")));
        assertNotNull(failure);
    }

    @Test
    void rejectsMissingEntitiesArray() {
        assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(stream("{\"other\": []}")));
    }

    @Test
    void rejectsEntryWithoutCode() {
        String json = "{\"entities\": [{\"slot\": \"SLOT-01\", \"base_weight\": 1.0, \"max_weight\": 1.5}]}";
        assertThrows(OntologyIngestionException.class, () -> parser.parse(stream(json)));
    }

    @Test
    void rejectsCodeNotMatchingPattern() {
        String json = "{\"entities\": [{\"code\": \"not-a-code\", \"slot\": \"SLOT-01\", \"base_weight\": 1.0, \"max_weight\": 1.5}]}";
        assertThrows(OntologyIngestionException.class, () -> parser.parse(stream(json)));
    }

    @Test
    void rejectsDuplicateCode() {
        String json = "{\"entities\": ["
                + "{\"code\": \"ENT-001\", \"slot\": \"SLOT-01\", \"base_weight\": 1.0, \"max_weight\": 1.5},"
                + "{\"code\": \"ENT-001\", \"slot\": \"SLOT-02\", \"base_weight\": 1.0, \"max_weight\": 1.5}"
                + "]}";
        assertThrows(OntologyIngestionException.class, () -> parser.parse(stream(json)));
    }

    @Test
    void rejectsSlotNotMatchingPattern() {
        String json = "{\"entities\": [{\"code\": \"ENT-001\", \"slot\": \"bad-slot\", \"base_weight\": 1.0, \"max_weight\": 1.5}]}";
        assertThrows(OntologyIngestionException.class, () -> parser.parse(stream(json)));
    }

    @Test
    void rejectsMaxWeightBelowBaseWeight() {
        String json = "{\"entities\": [{\"code\": \"ENT-001\", \"slot\": \"SLOT-01\", \"base_weight\": 5.0, \"max_weight\": 1.0}]}";
        assertThrows(OntologyIngestionException.class, () -> parser.parse(stream(json)));
    }

    @Test
    void rejectsNonNumericWeight() {
        String json = "{\"entities\": [{\"code\": \"ENT-001\", \"slot\": \"SLOT-01\", \"base_weight\": \"heavy\", \"max_weight\": 1.5}]}";
        assertThrows(OntologyIngestionException.class, () -> parser.parse(stream(json)));
    }

    @Test
    void acceptsWellFormedCatalogue() {
        String json = "{\"entities\": [{\"code\": \"ENT-001\", \"slot\": \"SLOT-01\", \"base_weight\": 1.0, \"max_weight\": 1.5}]}";
        OntologyRegistry registry = parser.parse(stream(json));
        assertNotNull(registry);
        assertTrue(registry.byCode("ENT-001") != null);
        assertEquals(1, registry.bySlot("SLOT-01").size());
    }
}
