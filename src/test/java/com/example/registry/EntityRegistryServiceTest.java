package com.example.registry;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EntityRegistryServiceTest {

    private static ByteArrayInputStream json(String s) {
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void ingestsValidCatalogueAndBindsCodesToSlots() {
        EntityRegistryService svc = new EntityRegistryService();
        svc.ingest(json("[\n"
                + "  {\"code\":\"ENT-001\",\"slot\":\"SLOT-00\"},\n"
                + "  {\"code\":\"ENT-002\",\"slot\":\"SLOT-01\"},\n"
                + "  {\"code\":\"ENT-003\",\"slot\":\"SLOT-00\"}\n"
                + "]"));

        assertEquals(3, svc.size());
        assertEquals("SLOT-00", svc.findByCode("ENT-001").getSlot());
        assertEquals("SLOT-01", svc.findByCode("ENT-002").getSlot());
    }

    @Test
    void slotLookupIsDeterministicAndSortedByCode() {
        EntityRegistryService svc = new EntityRegistryService();
        svc.ingest(json("[\n"
                + "  {\"code\":\"ENT-003\",\"slot\":\"SLOT-00\"},\n"
                + "  {\"code\":\"ENT-001\",\"slot\":\"SLOT-00\"},\n"
                + "  {\"code\":\"ENT-002\",\"slot\":\"SLOT-00\"}\n"
                + "]"));

        List<EntityRecord> members = svc.findBySlot("SLOT-00");
        assertEquals(3, members.size());
        assertEquals("ENT-001", members.get(0).getCode());
        assertEquals("ENT-002", members.get(1).getCode());
        assertEquals("ENT-003", members.get(2).getCode());
    }

    @Test
    void ingestionIsIdempotent() {
        String payload = "[\n"
                + "  {\"code\":\"ENT-001\",\"slot\":\"SLOT-00\"},\n"
                + "  {\"code\":\"ENT-002\",\"slot\":\"SLOT-01\"}\n"
                + "]";
        EntityRegistryService svc = new EntityRegistryService();
        svc.ingest(json(payload));
        int firstSize = svc.size();
        List<EntityRecord> firstSlot = svc.findBySlot("SLOT-00");

        svc.ingest(json(payload));

        assertEquals(firstSize, svc.size());
        assertEquals(firstSlot, svc.findBySlot("SLOT-00"));
    }

    @Test
    void missingCodeFailsWithMachineReadableError() {
        EntityRegistryService svc = new EntityRegistryService();
        RegistryException ex = assertThrows(RegistryException.class, () -> svc.ingest(json(
                "[{\"slot\":\"SLOT-00\"}]")));
        assertEquals(RegistryError.MISSING_CODE, ex.getError());
        assertTrue(ex.getMessage().contains("offset 1"));
    }

    @Test
    void duplicateCodeFails() {
        EntityRegistryService svc = new EntityRegistryService();
        RegistryException ex = assertThrows(RegistryException.class, () -> svc.ingest(json(
                "[{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\"},"
                        + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\"}]")));
        assertEquals(RegistryError.DUPLICATE_CODE, ex.getError());
        assertTrue(ex.getMessage().contains("ENT-001"));
    }

    @Test
    void freeTextInCodedFieldFails() {
        EntityRegistryService svc = new EntityRegistryService();
        RegistryException ex = assertThrows(RegistryException.class, () -> svc.ingest(json(
                "[{\"code\":\"some real name\",\"slot\":\"SLOT-00\"}]")));
        assertEquals(RegistryError.INVALID_CODE, ex.getError());
        assertTrue(ex.getMessage().contains("offset 1"));
    }

    @Test
    void invalidSlotFails() {
        EntityRegistryService svc = new EntityRegistryService();
        RegistryException ex = assertThrows(RegistryException.class, () -> svc.ingest(json(
                "[{\"code\":\"ENT-001\",\"slot\":\"not-a-slot\"}]")));
        assertEquals(RegistryError.INVALID_SLOT, ex.getError());
    }

    @Test
    void failedIngestionLeavesRegistryUnchanged() {
        EntityRegistryService svc = new EntityRegistryService();
        svc.ingest(json("[{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\"}]"));
        assertEquals(1, svc.size());

        assertThrows(RegistryException.class, () -> svc.ingest(json(
                "[{\"code\":\"ENT-002\",\"slot\":\"SLOT-01\"},"
                        + "{\"code\":\"ENT-002\",\"slot\":\"SLOT-02\"}]")));

        assertEquals(1, svc.size());
        assertNotNull(svc.findByCode("ENT-001"));
        assertNull(svc.findByCode("ENT-002"));
    }
}
