package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for catalogue parsing: malformed catalogues must be
 * refused with a coded error that never echoes the offending free text.
 */
class OntologyCatalogueParserFalsificationTest {

    private static OntologyRegistry parse(String json) {
        return new OntologyCatalogueParser()
                .parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void rejectsMalformedJson() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\": ["));
        assertEquals("MALFORMED_JSON", failure.errorCode());
    }

    @Test
    void rejectsCatalogueWithoutEntitiesArray() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"other\": []}"));
        assertEquals("MISSING_ENTITIES", failure.errorCode());
    }

    @Test
    void rejectsNonNumericWeight() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\","
                        + "\"base_weight\":\"heavy\",\"max_weight\":1.5}]}"));
        assertEquals("MISSING_WEIGHT", failure.errorCode());
    }

    @Test
    void rejectsMaxWeightBelowBaseWeight() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\","
                        + "\"base_weight\":5.0,\"max_weight\":1.5}]}"));
        assertEquals("INVALID_WEIGHT", failure.errorCode());
    }

    @Test
    void rejectsMalformedCodeWithoutEchoingIt() {
        String injected = "not-a-code-secret";
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\":[{\"code\":\"" + injected + "\",\"slot\":\"SLOT-00\","
                        + "\"base_weight\":1.0,\"max_weight\":1.5}]}"));
        assertEquals("INVALID_CODE", failure.errorCode());
        assertFalse(failure.getMessage().contains(injected));
    }

    @Test
    void t1CeilingHoldsForEveryTierUnderExtremeMultipliers() {
        OntologyEntity t1 = new OntologyEntity("ENT-001", "SLOT-00", 1.0d, 1.5d);
        OntologyEntity t2 = new OntologyEntity("ENT-002", "SLOT-00", 2.5d, 4.0d);
        OntologyEntity t3 = new OntologyEntity("ENT-003", "SLOT-00", 5.0d, 8.0d);

        for (double multiplier : new double[] {0.0d, 0.5d, 1.0d, 3.0d, 100.0d, 1_000_000.0d}) {
            assertTrue(t1.effectiveWeight(multiplier) <= 1.5d,
                    "T1 exceeded its hard ceiling at multiplier " + multiplier);
            assertTrue(t2.effectiveWeight(multiplier) <= 4.0d,
                    "T2 exceeded its ceiling at multiplier " + multiplier);
            assertTrue(t3.effectiveWeight(multiplier) <= 8.0d,
                    "T3 exceeded its ceiling at multiplier " + multiplier);
        }
    }
}
