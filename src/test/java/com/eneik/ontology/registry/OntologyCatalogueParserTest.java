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
 * parser refuses it. A parser that only accepts well-formed input is not
 * proven correct by a green happy-path run; it is proven by rejecting the
 * inputs it must reject (BARCAN-TAG-06, Popper D008).
 */
class OntologyCatalogueParserTest {

    private static OntologyRegistry parse(String json) {
        return new OntologyCatalogueParser()
                .parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void acceptsWellFormedCatalogue() {
        String json = "{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\","
                + "\"base_weight\":5.0,\"max_weight\":8.0}]}";

        OntologyRegistry registry = parse(json);

        assertNotNull(registry);
        OntologyEntity entity = registry.byCode("ENT-001");
        assertNotNull(entity);
        assertEquals("SLOT-01", entity.slot());
        assertEquals(5.0, entity.baseWeight(), 1e-9);
        assertEquals(8.0, entity.maxWeight(), 1e-9);
    }

    @Test
    void rejectsCodeThatIsNotEntForm() {
        String json = "{\"entities\":[{\"code\":\"not-a-code\",\"slot\":\"SLOT-01\","
                + "\"base_weight\":1.0,\"max_weight\":1.5}]}";

        OntologyIngestionException failure =
                assertThrows(OntologyIngestionException.class, () -> parse(json));

        assertTrue(failure.getMessage() != null && !failure.getMessage().isEmpty(),
                "rejection must carry a diagnostic message");
    }

    @Test
    void rejectsSlotThatIsNotSlotForm() {
        String json = "{\"entities\":[{\"code\":\"ENT-002\",\"slot\":\"free text\","
                + "\"base_weight\":1.0,\"max_weight\":1.5}]}";

        assertThrows(OntologyIngestionException.class, () -> parse(json));
    }

    @Test
    void rejectsDuplicateCode() {
        String json = "{\"entities\":["
                + "{\"code\":\"ENT-003\",\"slot\":\"SLOT-01\",\"base_weight\":1.0,\"max_weight\":1.5},"
                + "{\"code\":\"ENT-003\",\"slot\":\"SLOT-02\",\"base_weight\":1.0,\"max_weight\":1.5}"
                + "]}";

        assertThrows(OntologyIngestionException.class, () -> parse(json));
    }

    @Test
    void rejectsMaxWeightBelowBaseWeight() {
        String json = "{\"entities\":[{\"code\":\"ENT-004\",\"slot\":\"SLOT-01\","
                + "\"base_weight\":5.0,\"max_weight\":2.0}]}";

        assertThrows(OntologyIngestionException.class, () -> parse(json));
    }

    @Test
    void rejectsMissingWeight() {
        String json = "{\"entities\":[{\"code\":\"ENT-005\",\"slot\":\"SLOT-01\","
                + "\"base_weight\":1.0}]}";

        assertThrows(OntologyIngestionException.class, () -> parse(json));
    }

    @Test
    void rejectsMalformedJson() {
        assertThrows(OntologyIngestionException.class, () -> parse("{not json"));
    }

    @Test
    void rejectsCatalogueWithoutEntitiesArray() {
        assertThrows(OntologyIngestionException.class, () -> parse("{}"));
    }
}
