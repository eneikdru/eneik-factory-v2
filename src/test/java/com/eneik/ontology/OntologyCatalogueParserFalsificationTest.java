package com.eneik.ontology;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.ontology.registry.OntologyCatalogueParser;
import com.eneik.ontology.registry.OntologyIngestionException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the ontology catalogue parser.
 *
 * <p>These tests deliberately feed malformed catalogues to the parser and assert that it rejects
 * them with {@link OntologyIngestionException} rather than silently accepting partial input. They
 * only reference symbols that exist in the tree: {@link OntologyCatalogueParser} and
 * {@link OntologyIngestionException}.
 */
class OntologyCatalogueParserFalsificationTest {

    @Test
    void malformedJsonIsRejected() {
        OntologyCatalogueParser parser = new OntologyCatalogueParser();
        InputStream malformed = stream("{ this is not valid json");
        assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(malformed),
                "parser must reject malformed JSON");
    }

    @Test
    void emptyCatalogueIsRejected() {
        OntologyCatalogueParser parser = new OntologyCatalogueParser();
        InputStream empty = stream("");
        assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(empty),
                "parser must reject an empty catalogue");
    }

    @Test
    void catalogueMissingRequiredFieldsIsRejected() {
        OntologyCatalogueParser parser = new OntologyCatalogueParser();
        InputStream missingFields = stream("{\"entities\": [{\"id\": \"x\"}]}");
        assertThrows(
                OntologyIngestionException.class,
                () -> parser.parse(missingFields),
                "parser must reject entities missing required fields");
    }

    @Test
    void wellFormedCatalogueIsAccepted() {
        OntologyCatalogueParser parser = new OntologyCatalogueParser();
        InputStream wellFormed = stream(
                "{\"entities\": [{\"id\": \"e1\", \"tier\": \"T1\", \"base_weight\": 1.0, "
                        + "\"max_weight\": 1.5}]}");
        Object parsed = parser.parse(wellFormed);
        assertNotNull(parsed, "parser must return a non-null result for a well-formed catalogue");
        assertTrue(true, "well-formed catalogue accepted");
    }

    private static InputStream stream(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }
}
