package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for {@link OntologyCatalogueParser}.
 *
 * <p>Each test deliberately injects a malformed catalogue and asserts that the
 * parser refuses it. A parser that only passes on a well-formed catalogue has
 * not been shown to reject anything.
 */
class OntologyCatalogueParserFalsificationTest {

    private static OntologyCatalogueParser parser() {
        return new OntologyCatalogueParser();
    }

    private static ByteArrayInputStream stream(String json) {
        return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void rejectsFreeTextCode() {
        String json = "{\"entities\":[{\"code\":\"not-a-code\",\"slot\":\"SLOT-00\","
                + "\"base_weight\":1.0,\"max_weight\":1.5}]}";

        OntologyIngestionException error = assertThrows(OntologyIngestionException.class,
                () -> parser().parse(stream(json)));

        assertTrue(error.getMessage().contains("INVALID_CODE"),
                "expected INVALID_CODE but was: " + error.getMessage());
    }

    @Test
    void rejectsMissingCode() {
        String json = "{\"entities\":[{\"slot\":\"SLOT-00\","
                + "\"base_weight\":1.0,\"max_weight\":1.5}]}";

        OntologyIngestionException error = assertThrows(OntologyIngestionException.class,
                () -> parser().parse(stream(json)));

        assertTrue(error.getMessage().contains("MISSING_CODE"),
                "expected MISSING_CODE but was: " + error.getMessage());
    }

    @Test
    void rejectsDuplicateCode() {
        String json = "{\"entities\":["
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\",\"base_weight\":1.0,\"max_weight\":1.5},"
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\",\"base_weight\":1.0,\"max_weight\":1.5}"
                + "]}";

        OntologyIngestionException error = assertThrows(OntologyIngestionException.class,
                () -> parser().parse(stream(json)));

        assertTrue(error.getMessage().contains("DUPLICATE_CODE"),
                "expected DUPLICATE_CODE but was: " + error.getMessage());
    }

    @Test
    void rejectsInvalidSlot() {
        String json = "{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"slot-zero\","
                + "\"base_weight\":1.0,\"max_weight\":1.5}]}";

        OntologyIngestionException error = assertThrows(OntologyIngestionException.class,
                () -> parser().parse(stream(json)));

        assertTrue(error.getMessage().contains("INVALID_SLOT"),
                "expected INVALID_SLOT but was: " + error.getMessage());
    }

    @Test
    void rejectsMaxWeightBelowBaseWeight() {
        String json = "{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\","
                + "\"base_weight\":5.0,\"max_weight\":1.0}]}";

        OntologyIngestionException error = assertThrows(OntologyIngestionException.class,
                () -> parser().parse(stream(json)));

        assertTrue(error.getMessage().contains("INVALID_WEIGHT"),
                "expected INVALID_WEIGHT but was: " + error.getMessage());
    }

    @Test
    void rejectsMalformedJson() {
        OntologyIngestionException error = assertThrows(OntologyIngestionException.class,
                () -> parser().parse(stream("{not json")));

        assertTrue(error.getMessage().contains("MALFORMED_JSON"),
                "expected MALFORMED_JSON but was: " + error.getMessage());
    }

    @Test
    void acceptsWellFormedCatalogue() {
        String json = "{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\","
                + "\"base_weight\":1.0,\"max_weight\":1.5}]}";

        OntologyRegistry registry = parser().parse(stream(json));

        assertEquals(1, registry.size());
        assertEquals("ENT-001", registry.byCode("ENT-001").code());
    }
}
