package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the catalogue parser's code validation.
 *
 * <p>BARCAN-TAG-06 (Popper D008): the parser must be proven to reject
 * malformed catalogues, not merely proven to accept well-formed ones. Every
 * rejection path is asserted to name only the offending code, never the
 * free-text value that was supplied in its place.
 */
class OntologyCatalogueParserFalsificationTest {

    private static OntologyRegistry parse(String json) {
        return new OntologyCatalogueParser()
                .parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void rejectsFreeTextCodeAndDoesNotEchoIt() {
        String freeText = "Totally Not A Code";
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\":[{\"code\":\"" + freeText
                        + "\",\"slot\":\"SLOT-00\",\"base_weight\":1.0,\"max_weight\":1.5}]}"));
        assertEquals("INVALID_CODE", failure.errorCode());
        assertFalse(failure.getMessage().contains(freeText),
                "rejection message must not echo the rejected free text");
    }

    @Test
    void rejectsMissingSlot() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\":[{\"code\":\"ENT-001\","
                        + "\"base_weight\":1.0,\"max_weight\":1.5}]}"));
        assertEquals("MISSING_SLOT", failure.errorCode());
    }

    @Test
    void rejectsBaseWeightAboveMaxWeight() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\","
                        + "\"base_weight\":2.0,\"max_weight\":1.5}]}"));
        assertEquals("BASE_ABOVE_MAX", failure.errorCode());
    }

    @Test
    void rejectsT1CeilingAboveHardLimit() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\","
                        + "\"base_weight\":1.0,\"max_weight\":2.0}]}"));
        assertEquals("TIER_CEILING_EXCEEDED", failure.errorCode());
    }

    @Test
    void rejectsEmptyCatalogue() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\":[]}"));
        assertEquals("EMPTY_CATALOGUE", failure.errorCode());
    }

    @Test
    void rejectsMalformedJson() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\":[{"));
        assertEquals("MALFORMED_JSON", failure.errorCode());
    }

    @Test
    void t1EffectiveWeightNeverExceedsCeilingForAnyMultiplier() {
        OntologyEntity t1 = new OntologyEntity("ENT-001", "SLOT-00", 1.0d, 1.5d);
        for (double multiplier : new double[] {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1.0e9d}) {
            assertTrue(t1.effectiveWeight(multiplier) <= 1.5d,
                    "T1 exceeded 1.5 at multiplier " + multiplier);
        }
    }
}
