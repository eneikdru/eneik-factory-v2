package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the ontology catalogue parser's code validation.
 *
 * <p>Each test deliberately feeds a malformed catalogue and asserts the parser
 * refuses it. A parser that only passes well-formed input has not been shown to
 * reject anything; these tests are the attempt to break it.
 */
class OntologyCatalogueParserFalsificationTest {

    private final OntologyCatalogueParser parser = new OntologyCatalogueParser();

    private static ByteArrayInputStream stream(String json) {
        return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void rejectsCodeThatIsNotOfTheEntForm() {
        String json = "{\"entities\":[{\"code\":\"not-a-code\",\"slot\":\"SLOT-01\","
                + "\"base_weight\":1.0,\"max_weight\":1.5}]}";

        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(stream(json)));

        assertNotNull(failure.getMessage(), "failure must carry a diagnostic message");
        assertTrue(failure.getMessage().contains("ENT-xxx"),
                "message must explain the expected code form, got: " + failure.getMessage());
    }

    @Test
    void rejectsMissingCode() {
        String json = "{\"entities\":[{\"slot\":\"SLOT-01\","
                + "\"base_weight\":1.0,\"max_weight\":1.5}]}";

        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(stream(json)));

        assertTrue(failure.getMessage().toLowerCase().contains("code"),
                "message must name the missing code field, got: " + failure.getMessage());
    }

    @Test
    void rejectsDuplicateCode() {
        String json = "{\"entities\":["
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\",\"base_weight\":1.0,\"max_weight\":1.5},"
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-02\",\"base_weight\":1.0,\"max_weight\":1.5}"
                + "]}";

        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(stream(json)));

        assertTrue(failure.getMessage().contains("ENT-001"),
                "message must name the duplicated code, got: " + failure.getMessage());
    }

    @Test
    void rejectsSlotThatIsNotOfTheSlotForm() {
        String json = "{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"free text slot\","
                + "\"base_weight\":1.0,\"max_weight\":1.5}]}";

        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(stream(json)));

        assertTrue(failure.getMessage().contains("SLOT-xx"),
                "message must explain the expected slot form, got: " + failure.getMessage());
    }

    @Test
    void rejectsMaxWeightBelowBaseWeight() {
        String json = "{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\","
                + "\"base_weight\":5.0,\"max_weight\":1.0}]}";

        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(stream(json)));

        assertTrue(failure.getMessage().contains("ENT-001"),
                "message must name the offending code, got: " + failure.getMessage());
    }

    @Test
    void rejectsNonNumericWeight() {
        String json = "{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\","
                + "\"base_weight\":\"heavy\",\"max_weight\":1.5}]}";

        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(stream(json)));

        assertTrue(failure.getMessage().contains("base_weight"),
                "message must name the offending field, got: " + failure.getMessage());
    }

    @Test
    void rejectsMalformedJson() {
        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(stream("{not json")));

        assertNotNull(failure.getMessage(), "failure must carry a diagnostic message");
    }

    @Test
    void acceptsAWellFormedCatalogue() {
        String json = "{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\","
                + "\"base_weight\":1.0,\"max_weight\":1.5}]}";

        OntologyRegistry registry = parser.parse(stream(json));

        assertEquals(1, registry.bySlot("SLOT-01").size(),
                "a well-formed entry must be indexed under its slot");
        assertNotNull(registry.byCode("ENT-001"),
                "a well-formed entry must be retrievable by code");
    }
}
