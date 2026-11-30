package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EntityRegistryServiceTest {

    private static String catalogue(int count) {
        StringBuilder sb = new StringBuilder("{\"entities\":[");
        for (int i = 1; i <= count; i++) {
            if (i > 1) {
                sb.append(',');
            }
            String code = String.format("ENT-%03d", i);
            String slot = String.format("SLOT-%02d", (i - 1) % 13);
            sb.append("{\"code\":\"").append(code)
                    .append("\",\"slot\":\"").append(slot)
                    .append("\",\"base_weight\":1.0,\"max_weight\":1.5,\"offset\":").append(i)
                    .append('}');
        }
        return sb.append("]}").toString();
    }

    @Test
    void ingestsEightySixUniqueCodesBoundToSlots() {
        EntityRegistryService service = new EntityRegistryService();
        service.ingest(catalogue(86));
        assertEquals(86, service.size());
        assertEquals(86, service.codes().size());
        for (int i = 1; i <= 86; i++) {
            EntityRecord record = service.byCode(String.format("ENT-%03d", i));
            assertNotNull(record, "missing ENT-" + i);
            assertTrue(record.slot().matches("SLOT-\\d{2}"));
        }
    }

    @Test
    void rejectsMissingCodeWithoutLeakingFreeText() {
        EntityRegistryService service = new EntityRegistryService();
        String json = "{\"entities\":[{\"slot\":\"SLOT-01\",\"base_weight\":1.0,\"max_weight\":1.5,\"offset\":7}]}";
        RegistryException error = assertThrows(RegistryException.class, () -> service.ingest(json));
        assertEquals(RegistryError.MISSING_CODE, error.error());
        assertEquals(7, error.offset());
        assertEquals(0, service.size());
    }

    @Test
    void rejectsDuplicateCode() {
        EntityRegistryService service = new EntityRegistryService();
        String json = "{\"entities\":["
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\",\"base_weight\":1.0,\"max_weight\":1.5,\"offset\":1},"
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-02\",\"base_weight\":1.0,\"max_weight\":1.5,\"offset\":2}]}";
        RegistryException error = assertThrows(RegistryException.class, () -> service.ingest(json));
        assertEquals(RegistryError.DUPLICATE_CODE, error.error());
        assertEquals("ENT-001", error.code());
    }

    @Test
    void rejectsFreeTextInCodedField() {
        EntityRegistryService service = new EntityRegistryService();
        String json = "{\"entities\":[{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\","
                + "\"base_weight\":\"high\",\"max_weight\":1.5,\"offset\":3}]}";
        RegistryException error = assertThrows(RegistryException.class, () -> service.ingest(json));
        assertEquals(RegistryError.FREE_TEXT_IN_CODED_FIELD, error.error());
        assertEquals("ENT-001", error.code());
    }

    @Test
    void slotLookupIsDeterministicAndCodeOrdered() {
        EntityRegistryService service = new EntityRegistryService();
        service.ingest(catalogue(86));
        List<String> first = codesOf(service.bySlot("SLOT-00"));
        List<String> second = codesOf(service.bySlot("SLOT-00"));
        assertEquals(first, second);
        List<String> sorted = new ArrayList<>(first);
        sorted.sort(String::compareTo);
        assertEquals(sorted, first);
    }

    @Test
    void ingestionIsIdempotent() {
        EntityRegistryService service = new EntityRegistryService();
        String json = catalogue(86);
        service.ingest(json);
        List<String> firstCodes = new ArrayList<>(service.codes());
        service.ingest(json);
        assertEquals(86, service.size());
        assertEquals(firstCodes, service.codes());
    }

    @Test
    void tierCeilingClampsEffectiveWeight() {
        EntityRecord t1 = new EntityRecord("ENT-001", "SLOT-01", 1.0, 1.5);
        assertEquals(1.5, t1.effectiveWeight(100.0), 1e-9);
        EntityRecord t3 = new EntityRecord("ENT-002", "SLOT-02", 5.0, 8.0);
        assertEquals(8.0, t3.effectiveWeight(100.0), 1e-9);
    }

    private static List<String> codesOf(List<EntityRecord> records) {
        List<String> codes = new ArrayList<>(records.size());
        for (EntityRecord record : records) {
            codes.add(record.code());
        }
        return codes;
    }
}
