package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class OntologyIngestionServiceTest {

    private static String entry(String code, String slot) {
        return "{\"code\":\"" + code + "\",\"slot\":\"" + slot
                + "\",\"name\":\"Some Real Name\",\"base_weight\":1.0,\"max_weight\":1.5}";
    }

    private static String catalogue(String... entries) {
        return "{\"entities\":[" + String.join(",", entries) + "]}";
    }

    @Test
    void ingestsAllEntriesAndBindsEachToASlot() {
        OntologyIngestionService service = new OntologyIngestionService();
        OntologyRegistry registry = service.ingest(catalogue(
                entry("ENT-001", "SLOT-00"),
                entry("ENT-002", "SLOT-01"),
                entry("ENT-003", "SLOT-01")));

        assertEquals(3, registry.size());
        assertTrue(registry.findByCode("ENT-001").isPresent());
        assertEquals("SLOT-01", registry.findByCode("ENT-002").get().slot());
    }

    @Test
    void slotMembersAreReturnedInDeterministicCodeOrder() {
        OntologyIngestionService service = new OntologyIngestionService();
        OntologyRegistry registry = service.ingest(catalogue(
                entry("ENT-003", "SLOT-02"),
                entry("ENT-001", "SLOT-02"),
                entry("ENT-002", "SLOT-02")));

        List<OntologyEntity> members = registry.findBySlot("SLOT-02");
        assertEquals(3, members.size());
        assertEquals("ENT-001", members.get(0).code());
        assertEquals("ENT-002", members.get(1).code());
        assertEquals("ENT-003", members.get(2).code());
    }

    @Test
    void reingestionIsIdempotent() {
        OntologyIngestionService service = new OntologyIngestionService();
        String doc = catalogue(entry("ENT-001", "SLOT-00"), entry("ENT-002", "SLOT-01"));

        OntologyRegistry first = service.ingest(doc);
        OntologyRegistry second = service.ingest(doc);

        assertEquals(first.size(), second.size());
        assertEquals(first.all(), second.all());
        assertEquals(2, service.registry().size());
    }

    @Test
    void missingCodeFailsWithOffsetAndNoName() {
        OntologyIngestionService service = new OntologyIngestionService();
        String doc = catalogue("{\"slot\":\"SLOT-00\",\"name\":\"Secret Name\"}");

        OntologyIngestionException ex = assertThrows(OntologyIngestionException.class,
                () -> service.ingest(doc));
        assertEquals(OntologyIngestionException.Kind.MISSING_CODE, ex.kind());
        assertFalse(ex.getMessage().contains("Secret Name"));
    }

    @Test
    void duplicateCodeFailsNamingOnlyTheCode() {
        OntologyIngestionService service = new OntologyIngestionService();
        String doc = catalogue(entry("ENT-001", "SLOT-00"), entry("ENT-001", "SLOT-01"));

        OntologyIngestionException ex = assertThrows(OntologyIngestionException.class,
                () -> service.ingest(doc));
        assertEquals(OntologyIngestionException.Kind.DUPLICATE_CODE, ex.kind());
        assertEquals("ENT-001", ex.code());
        assertFalse(ex.getMessage().contains("Some Real Name"));
    }

    @Test
    void freeTextInCodedFieldFailsWithoutLeakingIt() {
        OntologyIngestionService service = new OntologyIngestionService();
        String doc = catalogue("{\"code\":\"Not A Code\",\"slot\":\"SLOT-00\"}");

        OntologyIngestionException ex = assertThrows(OntologyIngestionException.class,
                () -> service.ingest(doc));
        assertEquals(OntologyIngestionException.Kind.FREE_TEXT_IN_CODED_FIELD, ex.kind());
        assertFalse(ex.getMessage().contains("Not A Code"));
    }

    @Test
    void failedIngestLeavesPreviousSnapshotIntact() {
        OntologyIngestionService service = new OntologyIngestionService();
        service.ingest(catalogue(entry("ENT-001", "SLOT-00")));

        assertThrows(OntologyIngestionException.class,
                () -> service.ingest(catalogue("{\"slot\":\"SLOT-00\"}")));

        assertEquals(1, service.registry().size());
        assertTrue(service.registry().findByCode("ENT-001").isPresent());
    }

    @Test
    void effectiveWeightIsClampedToEntityCeiling() {
        OntologyEntity entity = new OntologyEntity("ENT-001", "SLOT-00", 1.0d, 1.5d);
        assertEquals(1.5d, entity.effectiveWeight(10.0d), 1e-9);
        assertEquals(1.0d, entity.effectiveWeight(1.0d), 1e-9);
    }
}
