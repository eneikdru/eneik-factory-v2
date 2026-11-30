package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class CodedRegistryLookupServiceTest {

    private static CodedRegistryLookupService service() {
        return new CodedRegistryLookupService(Arrays.asList(
                new CodedSlotResolution("ENT-042", "SLOT-CORE", "T3"),
                new CodedSlotResolution("ENT-007", "SLOT-CORE", "T1"),
                new CodedSlotResolution("ENT-100", "SLOT-AUX", "T2")));
    }

    @Test
    void resolvesKnownCodeToOwningSlot() {
        CodedSlotResolution resolution = service().resolveCode("ENT-042");
        assertEquals("ENT-042", resolution.getCode());
        assertEquals("SLOT-CORE", resolution.getSlot());
        assertEquals("T3", resolution.getTier());
    }

    @Test
    void resolutionTypesExposeNoRealNameField() {
        for (var method : CodedSlotResolution.class.getMethods()) {
            assertFalse(method.getName().toLowerCase().contains("name"),
                    "CodedSlotResolution must not expose a name field: " + method.getName());
        }
        for (var method : CodedMemberResolution.class.getMethods()) {
            assertFalse(method.getName().toLowerCase().contains("name"),
                    "CodedMemberResolution must not expose a name field: " + method.getName());
        }
    }

    @Test
    void unknownCodeYieldsCoded404() {
        RegistryLookupException error = assertThrows(RegistryLookupException.class,
                () -> service().resolveCode("ENT-999"));
        assertEquals(RegistryLookupException.ERROR_UNKNOWN_CODE, error.getErrorId());
        assertEquals(404, error.getHttpStatus());
        assertEquals(RegistryLookupException.ERROR_UNKNOWN_CODE, error.getMessage());
    }

    @Test
    void malformedCodeYieldsCoded400() {
        RegistryLookupException error = assertThrows(RegistryLookupException.class,
                () -> service().resolveCode("not-a-code"));
        assertEquals(RegistryLookupException.ERROR_MALFORMED_CODE, error.getErrorId());
        assertEquals(400, error.getHttpStatus());
    }

    @Test
    void nullCodeYieldsCoded400() {
        RegistryLookupException error = assertThrows(RegistryLookupException.class,
                () -> service().resolveCode(null));
        assertEquals(RegistryLookupException.ERROR_MALFORMED_CODE, error.getErrorId());
        assertEquals(400, error.getHttpStatus());
    }

    @Test
    void resolvesSlotToStableSortedMemberCodes() {
        CodedMemberResolution resolution = service().resolveSlot("SLOT-CORE");
        assertEquals("SLOT-CORE", resolution.getSlot());
        assertEquals(List.of("ENT-007", "ENT-042"), resolution.getMemberCodes());
    }

    @Test
    void repeatedSlotResolutionIsStable() {
        CodedRegistryLookupService service = service();
        assertEquals(service.resolveSlot("SLOT-CORE"), service.resolveSlot("SLOT-CORE"));
    }

    @Test
    void unknownSlotYieldsCoded404() {
        RegistryLookupException error = assertThrows(RegistryLookupException.class,
                () -> service().resolveSlot("SLOT-MISSING"));
        assertEquals(RegistryLookupException.ERROR_UNKNOWN_SLOT, error.getErrorId());
        assertEquals(404, error.getHttpStatus());
    }

    @Test
    void malformedSlotYieldsCoded400() {
        RegistryLookupException error = assertThrows(RegistryLookupException.class,
                () -> service().resolveSlot("core"));
        assertEquals(RegistryLookupException.ERROR_MALFORMED_CODE, error.getErrorId());
        assertEquals(400, error.getHttpStatus());
    }

    @Test
    void duplicateCodeIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new CodedRegistryLookupService(Arrays.asList(
                new CodedSlotResolution("ENT-042", "SLOT-CORE", "T3"),
                new CodedSlotResolution("ENT-042", "SLOT-AUX", "T2"))));
    }

    @Test
    void errorMessageCarriesNoStackTraceOrFileContent() {
        RegistryLookupException error = assertThrows(RegistryLookupException.class,
                () -> service().resolveCode("ENT-999"));
        String message = error.getMessage();
        assertTrue(message.startsWith("REGISTRY_"));
        assertFalse(message.contains("\tat "));
        assertFalse(message.contains(".java"));
    }
}
