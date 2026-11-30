package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the ontology catalogue parser (BARCAN-TAG-06).
 *
 * <p>Malformed catalogues must fail with a typed error code and must never
 * echo free-text names back into the exception message.
 */
class OntologyCatalogueFalsificationTest {

    private static OntologyRegistry parse(String json) {
        return new OntologyCatalogueParser()
                .parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void malformedCatalogueNeverLeaksFreeTextName() {
        String secret = "Zq7InjectedBlockedToken";
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\":[{\"name\":\"" + secret + "\","
                        + "\"slot\":\"SLOT-00\"}]}"));
        assertEquals("MISSING_CODE", failure.errorCode());
        assertTrue(!failure.getMessage().contains(secret));
    }

    @Test
    void duplicateCodeIsRejectedEvenWhenWeightsDiffer() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\":["
                        + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\",\"base_weight\":1.0,\"max_weight\":1.5},"
                        + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\",\"base_weight\":2.5,\"max_weight\":4.0}"
                        + "]}"));
        assertEquals("DUPLICATE_CODE", failure.errorCode());
    }

    @Test
    void freeTextSlotIsRejected() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"Slot One\","
                        + "\"base_weight\":1.0,\"max_weight\":1.5}]}"));
        assertEquals("INVALID_SLOT", failure.errorCode());
    }

    @Test
    void t1CeilingHoldsUnderExtremeMultiplier() {
        OntologyEntity t1 = new OntologyEntity("ENT-001", "SLOT-00", 1.0d, 1.5d);
        for (double multiplier : new double[] {0.0d, 1.0d, 2.0d, 10.0d, 1.0e9d}) {
            assertTrue(t1.effectiveWeight(multiplier) <= 1.5d, "multiplier=" + multiplier);
        }
    }
}
