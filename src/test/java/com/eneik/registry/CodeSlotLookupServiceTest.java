package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class CodeSlotLookupServiceTest {

    private static CodeSlotLookupService service() {
        return new CodeSlotLookupService(Arrays.asList(
                new CodeSlotResolution("ENT-042", "SLOT-A", "T3", 5.0),
                new CodeSlotResolution("ENT-007", "SLOT-A", "T1", 1.0),
                new CodeSlotResolution("ENT-100", "SLOT-B", "T2", 2.5)));
    }

    @Test
    void resolvesKnownCodeToOwningSlot() {
        CodeSlotResolution resolution = service().resolveCode("ENT-042");
        assertEquals("ENT-042", resolution.code());
        assertEquals("SLOT-A", resolution.slot());
        assertEquals("T3", resolution.tier());
        assertEquals(5.0, resolution.effectiveWeight(), 0.0);
    }

    @Test
    void resolutionCarriesNoRealNameField() {
        CodeSlotResolution resolution = service().resolveCode("ENT-042");
        String rendered = resolution.toString();
        assertFalse(rendered.toLowerCase().contains("name"),
                "resolution must not expose a real-name field: " + rendered);
    }

    @Test
    void unknownCodeYieldsCoded404() {
        RegistryLookupException ex = assertThrows(RegistryLookupException.class,
                () -> service().resolveCode("ENT-999"));
        assertEquals(RegistryErrorCode.UNKNOWN_CODE, ex.errorCode());
        assertEquals("REG-404-UNKNOWN-CODE", ex.codedIdentifier());
        assertEquals("REG-404-UNKNOWN-CODE", ex.getMessage());
    }

    @Test
    void malformedCodeYieldsCoded400() {
        RegistryLookupException blank = assertThrows(RegistryLookupException.class,
                () -> service().resolveCode("   "));
        assertEquals(RegistryErrorCode.MALFORMED_CODE, blank.errorCode());
        assertEquals("REG-400-MALFORMED-CODE", blank.codedIdentifier());

        RegistryLookupException nullCode = assertThrows(RegistryLookupException.class,
                () -> service().resolveCode(null));
        assertEquals(RegistryErrorCode.MALFORMED_CODE, nullCode.errorCode());
    }

    @Test
    void resolvesSlotToStableOrderedMemberCodes() {
        SlotMembersResolution resolution = service().resolveSlot("SLOT-A");
        assertEquals("SLOT-A", resolution.slot());
        assertEquals(Arrays.asList("ENT-007", "ENT-042"), resolution.memberCodes());
    }

    @Test
    void slotMemberOrderIsDeterministicAcrossInstances() {
        List<String> first = service().resolveSlot("SLOT-A").memberCodes();
        List<String> second = service().resolveSlot("SLOT-A").memberCodes();
        assertEquals(first, second);
    }

    @Test
    void unknownSlotYieldsCoded404() {
        RegistryLookupException ex = assertThrows(RegistryLookupException.class,
                () -> service().resolveSlot("SLOT-Z"));
        assertEquals(RegistryErrorCode.UNKNOWN_SLOT, ex.errorCode());
        assertEquals("REG-404-UNKNOWN-SLOT", ex.codedIdentifier());
    }

    @Test
    void malformedSlotYieldsCoded400() {
        RegistryLookupException ex = assertThrows(RegistryLookupException.class,
                () -> service().resolveSlot(""));
        assertEquals(RegistryErrorCode.MALFORMED_SLOT, ex.errorCode());
        assertEquals("REG-400-MALFORMED-SLOT", ex.codedIdentifier());
    }

    @Test
    void slotMembersAreImmutable() {
        SlotMembersResolution resolution = service().resolveSlot("SLOT-A");
        assertThrows(UnsupportedOperationException.class,
                () -> resolution.memberCodes().add("ENT-666"));
    }

    @Test
    void errorMessagesNeverContainRawInput() {
        RegistryLookupException ex = assertThrows(RegistryLookupException.class,
                () -> service().resolveCode("ENT-SECRET-NAME"));
        assertFalse(ex.getMessage().contains("SECRET"),
                "error message must not echo raw input: " + ex.getMessage());
        assertTrue(ex.getMessage().startsWith("REG-"));
    }
}
