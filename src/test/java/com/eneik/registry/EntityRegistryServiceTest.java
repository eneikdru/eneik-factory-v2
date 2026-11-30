package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EntityRegistryServiceTest {

    private static EntityRegistryService service() {
        Map<String, String> meta42 = new LinkedHashMap<>();
        meta42.put("kind", "T2");
        meta42.put("tier", "T2");
        return new EntityRegistryService(Arrays.asList(
                new RegistryEntry("ENT-001", "SLOT-ALPHA", Collections.singletonMap("kind", "T1")),
                new RegistryEntry("ENT-002", "SLOT-ALPHA", Collections.singletonMap("kind", "T1")),
                new RegistryEntry("ENT-042", "SLOT-BETA", meta42),
                new RegistryEntry("ENT-043", "SLOT-BETA", Collections.singletonMap("kind", "T2"))));
    }

    @Test
    void resolvesKnownCodeToOwningSlotAndCodedMetadata() {
        EntityRegistryService.ResolutionResult result = service().resolveCode("ENT-042");
        assertTrue(result.isFound());
        assertEquals("ENT-042", result.code());
        assertEquals("SLOT-BETA", result.slot());
        assertEquals("T2", result.metadata().get("kind"));
        assertNull(result.errorCode());
    }

    @Test
    void resolutionResultHasNoRealNameField() {
        EntityRegistryService.ResolutionResult result = service().resolveCode("ENT-042");
        assertFalse(result.metadata().containsKey("name"));
        assertFalse(result.metadata().containsKey("realName"));
        assertFalse(result.metadata().containsKey("real_name"));
    }

    @Test
    void unknownCodeReturnsCodedError() {
        EntityRegistryService.ResolutionResult result = service().resolveCode("ENT-999");
        assertFalse(result.isFound());
        assertEquals(EntityRegistryService.ErrorCode.ERR_UNKNOWN_CODE, result.errorCode());
        assertNull(result.code());
        assertNull(result.slot());
    }

    @Test
    void malformedCodeReturnsCodedError() {
        EntityRegistryService service = service();
        assertEquals(EntityRegistryService.ErrorCode.ERR_MALFORMED_CODE,
                service.resolveCode("not-a-code").errorCode());
        assertEquals(EntityRegistryService.ErrorCode.ERR_MALFORMED_CODE,
                service.resolveCode("ENT-42").errorCode());
        assertEquals(EntityRegistryService.ErrorCode.ERR_MALFORMED_CODE,
                service.resolveCode(null).errorCode());
        assertEquals(EntityRegistryService.ErrorCode.ERR_MALFORMED_CODE,
                service.resolveCode("").errorCode());
    }

    @Test
    void slotResolutionReturnsAllMemberCodesInStableOrder() {
        EntityRegistryService.SlotResult result = service().resolveSlot("SLOT-ALPHA");
        assertTrue(result.isFound());
        assertEquals("SLOT-ALPHA", result.slot());
        assertEquals(Arrays.asList("ENT-001", "ENT-002"), result.codes());
    }

    @Test
    void slotResolutionOrderIsIndependentOfInsertionOrder() {
        EntityRegistryService reversed = new EntityRegistryService(Arrays.asList(
                new RegistryEntry("ENT-002", "SLOT-ALPHA", Collections.emptyMap()),
                new RegistryEntry("ENT-001", "SLOT-ALPHA", Collections.emptyMap())));
        assertEquals(Arrays.asList("ENT-001", "ENT-002"), reversed.resolveSlot("SLOT-ALPHA").codes());
    }

    @Test
    void unknownSlotReturnsCodedError() {
        EntityRegistryService.SlotResult result = service().resolveSlot("SLOT-OMEGA");
        assertFalse(result.isFound());
        assertEquals(EntityRegistryService.ErrorCode.ERR_UNKNOWN_SLOT, result.errorCode());
        assertTrue(result.codes().isEmpty());
    }

    @Test
    void malformedSlotReturnsCodedError() {
        EntityRegistryService service = service();
        assertEquals(EntityRegistryService.ErrorCode.ERR_MALFORMED_SLOT,
                service.resolveSlot(null).errorCode());
        assertEquals(EntityRegistryService.ErrorCode.ERR_MALFORMED_SLOT,
                service.resolveSlot("  ").errorCode());
    }

    @Test
    void duplicateCodeIsRejectedAtConstruction() {
        List<RegistryEntry> entries = Arrays.asList(
                new RegistryEntry("ENT-001", "SLOT-ALPHA", Collections.emptyMap()),
                new RegistryEntry("ENT-001", "SLOT-BETA", Collections.emptyMap()));
        assertThrows(IllegalArgumentException.class, () -> new EntityRegistryService(entries));
    }

    @Test
    void loaderParsesCodedRegistryResource() throws Exception {
        EntityRegistryService loaded = EntityRegistryLoader.loadFromClasspath("registry/ONTOLOGY_ENTITIES.json");
        assertNotNull(loaded);
        assertTrue(loaded.size() >= 5);
        EntityRegistryService.ResolutionResult result = loaded.resolveCode("ENT-042");
        assertTrue(result.isFound());
        assertEquals("SLOT-BETA", result.slot());
        assertEquals(Arrays.asList("ENT-042", "ENT-043"), loaded.resolveSlot("SLOT-BETA").codes());
    }
}
