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
 * Falsification tests for the ontology catalogue parser.
 *
 * <p>Each test deliberately feeds a malformed catalogue and asserts the parser
 * refuses it. A parser that only passes on a well-formed catalogue has not been
 * shown to reject anything; these tests are the counter-examples.
 */
class OntologyCatalogueFalsificationTest {

    private static InputStream stream(String json) {
        return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void rejectsFreeTextCode() {
        String json = "{\"entities\":[{\"code\":\"not-a-code\",\"slot\":\"SLOT-00\","
                + "\"base_weight\":1.0,\"max_weight\":1.5}]}";
        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> new OntologyCatalogueParser().parse(stream(json)));
        assertNotNull(failure.getMessage(), "failure must carry a diagnostic message");
        assertTrue(failure.getMessage().contains("ENT-xxx"),
                "message must name the expected code shape, not the offending text");
    }

    @Test
    void rejectsMalformedSlot() {
        String json = "{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"slot-zero\","
                + "\"base_weight\":1.0,\"max_weight\":1.5}]}";
        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> new OntologyCatalogueParser().parse(stream(json)));
        assertTrue(failure.getMessage().contains("SLOT-xx"),
                "message must name the expected slot shape");
    }

    @Test
    void rejectsDuplicateCode() {
        String json = "{\"entities\":["
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\",\"base_weight\":1.0,\"max_weight\":1.5},"
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\",\"base_weight\":1.0,\"max_weight\":1.5}"
                + "]}";
        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> new OntologyCatalogueParser().parse(stream(json)));
        assertTrue(failure.getMessage().toLowerCase().contains("more than once"),
                "duplicate codes must be refused");
    }

    @Test
    void rejectsMaxWeightBelowBaseWeight() {
        String json = "{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\","
                + "\"base_weight\":5.0,\"max_weight\":1.0}]}";
        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> new OntologyCatalogueParser().parse(stream(json)));
        assertTrue(failure.getMessage().toLowerCase().contains("below"),
                "max_weight below base_weight must be refused");
    }

    @Test
    void rejectsNonNumericWeight() {
        String json = "{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\","
                + "\"base_weight\":\"heavy\",\"max_weight\":1.5}]}";
        OntologyIngestionException failure = assertThrows(
                OntologyIngestionException.class,
                () -> new OntologyCatalogueParser().parse(stream(json)));
        assertTrue(failure.getMessage().contains("base_weight"),
                "message must name the offending field");
    }

    @Test
    void rejectsMalformedJson() {
        assertThrows(
                OntologyIngestionException.class,
                () -> new OntologyCatalogueParser().parse(stream("{not json")));
    }

    @Test
    void acceptsWellFormedCatalogue() {
        String json = "{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\","
                + "\"base_weight\":5.0,\"max_weight\":8.0}]}";
        OntologyRegistry registry = new OntologyCatalogueParser().parse(stream(json));
        assertEquals(1, registry.bySlot("SLOT-00").size(),
                "a well-formed catalogue must be accepted");
    }
}
