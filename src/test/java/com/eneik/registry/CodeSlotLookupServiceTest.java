package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CodeSlotLookupServiceTest {

    private final CodeSlotLookupService service = new CodeSlotLookupService(Map.of(
            "ENT-042", "SLOT-A",
            "ENT-007", "SLOT-A",
            "ENT-100", "SLOT-B"));

    @Test
    void resolvesKnownCodeToOwningSlot() {
        CodedResolution resolution = service.resolveCode("ENT-042");
        assertEquals("ENT-042", resolution.code());
        assertEquals("SLOT-A", resolution.slot());
        assertTrue(resolution.memberCodes().isEmpty());
    }

    @Test
    void resolutionCarriesNoRealNameField() {
        CodedResolution resolution = service.resolveCode("ENT-042");
        assertFalse(resolution.toString().toLowerCase().contains("name"));
    }

    @Test
    void unknownCodeYieldsCodedError() {
        RegistryLookupException ex = assertThrows(RegistryLookupException.class,
                () -> service.resolveCode("ENT-999"));
        assertEquals(RegistryLookupException.UNKNOWN_CODE, ex.errorCode());
    }

    @Test
    void malformedCodeYieldsCodedError() {
        RegistryLookupException ex = assertThrows(RegistryLookupException.class,
                () -> service.resolveCode("not-a-code"));
        assertEquals(RegistryLookupException.MALFORMED_CODE, ex.errorCode());
    }

    @Test
    void nullCodeYieldsCodedError() {
        RegistryLookupException ex = assertThrows(RegistryLookupException.class,
                () -> service.resolveCode(null));
        assertEquals(RegistryLookupException.MALFORMED_CODE, ex.errorCode());
    }

    @Test
    void resolvesSlotToMemberCodesInStableOrder() {
        CodedResolution resolution = service.resolveSlot("SLOT-A");
        assertEquals("SLOT-A", resolution.slot());
        assertEquals(List.of("ENT-007", "ENT-042"), resolution.memberCodes());
    }

    @Test
    void unknownSlotYieldsCodedError() {
        RegistryLookupException ex = assertThrows(RegistryLookupException.class,
                () -> service.resolveSlot("SLOT-Z"));
        assertEquals(RegistryLookupException.UNKNOWN_SLOT, ex.errorCode());
    }

    @Test
    void malformedSlotYieldsCodedError() {
        RegistryLookupException ex = assertThrows(RegistryLookupException.class,
                () -> service.resolveSlot("bad slot"));
        assertEquals(RegistryLookupException.MALFORMED_SLOT, ex.errorCode());
    }
}
