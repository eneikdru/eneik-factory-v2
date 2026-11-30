package com.example.registry;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WeightModelLoaderTest {

    private static ByteArrayInputStream json(String body) {
        return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void parsesValidCatalogueIntoCodeOnlyRecords() {
        String body = "["
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\",\"base_weight\":5.0,\"max_weight\":8.0},"
                + "{\"code\":\"ENT-002\",\"slot\":\"SLOT-01\",\"base_weight\":1.0,\"max_weight\":1.5}"
                + "]";
        List<EntityRecord> records = new WeightModelLoader().load(json(body));
        assertEquals(2, records.size());
        assertEquals("ENT-001", records.get(0).getCode());
        assertEquals("SLOT-00", records.get(0).getSlot());
    }

    @Test
    void missingCodeFailsWithMachineReadableError() {
        String body = "[{\"slot\":\"SLOT-00\",\"base_weight\":1.0,\"max_weight\":1.5}]";
        RegistryException ex = assertThrows(RegistryException.class,
                () -> new WeightModelLoader().load(json(body)));
        assertEquals(RegistryError.MISSING_CODE, ex.getError());
        assertTrue(ex.getMessage().contains("offset=1"));
    }

    @Test
    void duplicateCodeFailsWithMachineReadableError() {
        String body = "["
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\",\"base_weight\":1.0,\"max_weight\":1.5},"
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\",\"base_weight\":1.0,\"max_weight\":1.5}"
                + "]";
        RegistryException ex = assertThrows(RegistryException.class,
                () -> new WeightModelLoader().load(json(body)));
        assertEquals(RegistryError.DUPLICATE_CODE, ex.getError());
        assertEquals("ENT-001", ex.getCode());
    }

    @Test
    void freeTextInCodedFieldFailsWithoutLeakingTheText() {
        String body = "[{\"code\":\"ENT-001\",\"slot\":\"not a slot\","
                + "\"base_weight\":1.0,\"max_weight\":1.5}]";
        RegistryException ex = assertThrows(RegistryException.class,
                () -> new WeightModelLoader().load(json(body)));
        assertEquals(RegistryError.MALFORMED_SLOT, ex.getError());
        assertTrue(ex.getMessage().contains("ENT-001"));
        assertTrue(!ex.getMessage().contains("not a slot"));
    }

    @Test
    void slotOutsideRangeFails() {
        String body = "[{\"code\":\"ENT-001\",\"slot\":\"SLOT-13\","
                + "\"base_weight\":1.0,\"max_weight\":1.5}]";
        RegistryException ex = assertThrows(RegistryException.class,
                () -> new WeightModelLoader().load(json(body)));
        assertEquals(RegistryError.MALFORMED_SLOT, ex.getError());
    }
}
