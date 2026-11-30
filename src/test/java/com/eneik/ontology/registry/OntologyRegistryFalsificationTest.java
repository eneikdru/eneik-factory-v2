package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the ontology registry.
 *
 * <p>These tests deliberately feed malformed catalogues and code-only lookups
 * so the registry is proven to fail when it must, not merely proven to pass on
 * a well-formed file. Every assertion is deterministic: no clock, no random
 * source, no network.
 */
class OntologyRegistryFalsificationTest {

    private static InputStream stream(String json) {
        return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
    }

    private static final String VALID_CATALOGUE = "{\n"
            + "  \"entities\": [\n"
            + "    {\"code\": \"ENT-001\", \"slot\": \"SLOT-01\", \"base_weight\": 5.0, \"max_weight\": 8.0},\n"
            + "    {\"code\": \"ENT-002\", \"slot\": \"SLOT-01\", \"base_weight\": 2.5, \"max_weight\": 4.0},\n"
            + "    {\"code\": \"ENT-003\", \"slot\": \"SLOT-02\", \"base_weight\": 1.0, \"max_weight\": 1.5}\n"
            + "  ]\n"
            + "}\n";

    @Test
    void parsesValidCatalogueAndIndexesByCodeAndSlot() {
        OntologyRegistry registry = new OntologyCatalogueParser().parse(stream(VALID_CATALOGUE));

        assertEquals(3, registry.size());
        assertNotNull(registry.byCode("ENT-001"));
        assertEquals("SLOT-01", registry.byCode("ENT-001").slot());

        List<OntologyEntity> slotOne = registry.bySlot("SLOT-01");
        assertEquals(2, slotOne.size());
        assertEquals("ENT-001", slotOne.get(0).code());
        assertEquals("ENT-002", slotOne.get(1).code());
    }

    @Test
    void unknownCodeAndUnknownSlotReturnNullAndEmptyRatherThanThrow() {
        OntologyRegistry registry = new OntologyCatalogueParser().parse(stream(VALID_CATALOGUE));

        assertNull(registry.byCode("ENT-999"));
        assertTrue(registry.bySlot("SLOT-99").isEmpty());
    }

    @Test
    void rejectsCatalogueMissingCode() {
        String malformed = "{\"entities\": [{\"slot\": \"SLOT-01\", \"base_weight\": 1.0, \"max_weight\": 1.5}]}";

        assertThrows(OntologyIngestionException.class,
                () -> new OntologyCatalogueParser().parse(stream(malformed)));
    }

    @Test
    void rejectsCatalogueWithNonNumericWeight() {
        String malformed = "{\"entities\": [{\"code\": \"ENT-001\", \"slot\": \"SLOT-01\", "
                + "\"base_weight\": \"heavy\", \"max_weight\": 1.5}]}";

        assertThrows(OntologyIngestionException.class,
                () -> new OntologyCatalogueParser().parse(stream(malformed)));
    }

    @Test
    void rejectsCatalogueWhereBaseWeightExceedsMaxWeight() {
        String malformed = "{\"entities\": [{\"code\": \"ENT-001\", \"slot\": \"SLOT-01\", "
                + "\"base_weight\": 9.0, \"max_weight\": 1.5}]}";

        assertThrows(OntologyIngestionException.class,
                () -> new OntologyCatalogueParser().parse(stream(malformed)));
    }

    @Test
    void rejectsEmptyCatalogue() {
        assertThrows(OntologyIngestionException.class,
                () -> new OntologyCatalogueParser().parse(stream("{\"entities\": []}")));
    }

    @Test
    void rejectsUnparseableJson() {
        assertThrows(OntologyIngestionException.class,
                () -> new OntologyCatalogueParser().parse(stream("not json at all")));
    }

    @Test
    void entityExposesCodeOnlyAndNeverAPlaintextName() {
        OntologyEntity entity = new OntologyEntity("ENT-001", "SLOT-01", 5.0, 8.0);

        assertEquals("ENT-001", entity.code());
        assertEquals("SLOT-01", entity.slot());
        // toString must not leak anything beyond the code and slot binding.
        assertEquals("OntologyEntity[ENT-001 -> SLOT-01]", entity.toString());
    }

    @Test
    void effectiveWeightIsCappedByMaxWeightForAnyMultiplier() {
        OntologyEntity t1 = new OntologyEntity("ENT-003", "SLOT-02", 1.0, 1.5);

        assertEquals(1.0, t1.effectiveWeight(1.0), 1e-9);
        assertEquals(1.5, t1.effectiveWeight(1.5), 1e-9);
        assertEquals(1.5, t1.effectiveWeight(100.0), 1e-9);
        assertEquals(1.5, t1.effectiveWeight(Double.MAX_VALUE), 1e-9);
    }

    @Test
    void effectiveWeightRejectsNegativeAndNaNMultiplier() {
        OntologyEntity entity = new OntologyEntity("ENT-001", "SLOT-01", 5.0, 8.0);

        assertThrows(IllegalArgumentException.class, () -> entity.effectiveWeight(-1.0));
        assertThrows(IllegalArgumentException.class, () -> entity.effectiveWeight(Double.NaN));
    }

    @Test
    void reloadIsIdempotentAndKeepsSameState() {
        OntologyRegistryService service = new OntologyRegistryService(
                "/ontology/ONTOLOGY_ENTITIES.json", new OntologyCatalogueParser());

        int before = service.registry().size();
        OntologyRegistry reloaded = service.reload();

        assertEquals(before, reloaded.size());
        assertEquals(before, service.registry().size());
    }
}
