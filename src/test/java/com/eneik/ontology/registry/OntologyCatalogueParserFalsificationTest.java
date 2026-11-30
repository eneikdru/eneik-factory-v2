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
 * <p>Each test deliberately feeds a malformed catalogue and asserts that the
 * parser refuses it with a typed, code-only error. A parser that only passes
 * on well-formed input has not been proven to reject anything.
 */
class OntologyCatalogueParserFalsificationTest {

    private final OntologyCatalogueParser parser = new OntologyCatalogueParser();

    private static ByteArrayInputStream json(String body) {
        return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
    }

    private static String describe(Throwable failure) {
        String message = failure.getMessage();
        return message == null ? failure.toString() : message;
    }

    @Test
    void rejectsMalformedJson() {
        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(json("{ not json")));
        assertTrue(describe(failure).contains("MALFORMED_JSON"),
                "malformed JSON must be reported with a stable code");
    }

    @Test
    void rejectsCatalogueWithoutEntitiesArray() {
        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(json("{\"other\": []}")));
        assertTrue(describe(failure).contains("MISSING_ENTITIES"),
                "a catalogue without entities must be rejected");
    }

    @Test
    void rejectsFreeTextCode() {
        String body = "{\"entities\":[{\"code\":\"not-a-code\",\"slot\":\"SLOT-01\","
                + "\"base_weight\":1.0,\"max_weight\":1.5}]}";
        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(json(body)));
        assertTrue(describe(failure).contains("INVALID_CODE"),
                "a free-text code must be rejected, never silently accepted");
    }

    @Test
    void rejectsDuplicateCode() {
        String body = "{\"entities\":["
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\",\"base_weight\":1.0,\"max_weight\":1.5},"
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-02\",\"base_weight\":1.0,\"max_weight\":1.5}"
                + "]}";
        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(json(body)));
        assertTrue(describe(failure).contains("DUPLICATE_CODE"),
                "duplicate codes must be rejected");
    }

    @Test
    void rejectsMaxWeightBelowBaseWeight() {
        String body = "{\"entities\":[{\"code\":\"ENT-002\",\"slot\":\"SLOT-01\","
                + "\"base_weight\":5.0,\"max_weight\":1.0}]}";
        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(json(body)));
        assertTrue(describe(failure).contains("INVALID_WEIGHT"),
                "max_weight below base_weight must be rejected");
    }

    @Test
    void acceptsWellFormedCatalogue() {
        String body = "{\"entities\":[{\"code\":\"ENT-003\",\"slot\":\"SLOT-01\","
                + "\"base_weight\":1.0,\"max_weight\":1.5}]}";
        OntologyRegistry registry = parser.parse(json(body));
        assertEquals(1, registry.bySlot("SLOT-01").size(),
                "a well-formed catalogue must be accepted");
    }
}
