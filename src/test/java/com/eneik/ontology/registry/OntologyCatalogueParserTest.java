package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class OntologyCatalogueParserTest {

    private static OntologyRegistry parse(String json) {
        return new OntologyCatalogueParser()
                .parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void parsesValidCatalogueAndBindsCodesToSlots() {
        OntologyRegistry registry = parse("{\"entities\":["
                + "{\"code\":\"ENT-002\",\"slot\":\"SLOT-01\",\"base_weight\":2.5,\"max_weight\":4.0},"
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\",\"base_weight\":1.0,\"max_weight\":1.5}"
                + "]}");

        assertEquals(2, registry.size());
        List<OntologyEntity> members = registry.bySlot("SLOT-01");
        assertEquals(2, members.size());
        assertEquals("ENT-001", members.get(0).code());
        assertEquals("ENT-002", members.get(1).code());
    }

    @Test
    void rejectsMissingCodeWithoutLeakingName() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\":[{\"name\":\"Secret Name\",\"slot\":\"SLOT-00\"}]}"));
        assertEquals("MISSING_CODE", failure.errorCode());
        assertTrue(!failure.getMessage().contains("Secret Name"));
    }

    @Test
    void rejectsDuplicateCode() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\":["
                        + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\",\"base_weight\":1.0,\"max_weight\":1.5},"
                        + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\",\"base_weight\":1.0,\"max_weight\":1.5}"
                        + "]}"));
        assertEquals("DUPLICATE_CODE", failure.errorCode());
    }

    @Test
    void rejectsFreeTextInCodedField() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"Slot One\","
                        + "\"base_weight\":1.0,\"max_weight\":1.5}]}"));
        assertEquals("INVALID_SLOT", failure.errorCode());
    }

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        OntologyEntity t1 = new OntologyEntity("ENT-001", "SLOT-00", 1.0d, 1.5d);
        for (double multiplier : new double[] {0.0d, 1.0d, 2.0d, 10.0d, 1000.0d}) {
            assertTrue(t1.effectiveWeight(multiplier) <= 1.5d);
        }
    }
}
