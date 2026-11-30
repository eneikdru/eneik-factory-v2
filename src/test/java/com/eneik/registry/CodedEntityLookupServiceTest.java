package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class CodedEntityLookupServiceTest {

    private final CodedEntityLookupService service = new CodedEntityLookupService();

    @Test
    void resolvesKnownCodeToSlotWithoutRealName() {
        CodedEntity entity = service.resolveCode("ENT-042");
        assertEquals("ENT-042", entity.getCode());
        assertFalse(entity.getSlot().isBlank());
        assertTrue(entity.getMetadata().keySet().stream().noneMatch(k -> k.toLowerCase().contains("name")));
    }

    @Test
    void rejectsMalformedCodeWithCodedError() {
        RegistryException e = assertThrows(RegistryException.class, () -> service.resolveCode("not-a-code"));
        assertEquals(CodedEntityLookupService.ERROR_MALFORMED_CODE, e.getErrorCode());
        assertEquals(400, e.getHttpStatus());
    }

    @Test
    void rejectsUnknownCodeWithCodedError() {
        RegistryException e = assertThrows(RegistryException.class, () -> service.resolveCode("ZZZ-999"));
        assertEquals(CodedEntityLookupService.ERROR_UNKNOWN_CODE, e.getErrorCode());
        assertEquals(404, e.getHttpStatus());
    }

    @Test
    void slotMembersAreStableAndSorted() {
        String slot = service.resolveCode("ENT-042").getSlot();
        List<String> first = service.resolveSlot(slot);
        List<String> second = service.resolveSlot(slot);
        assertEquals(first, second);
        List<String> sorted = first.stream().sorted().toList();
        assertEquals(sorted, first);
    }

    @Test
    void rejectsUnknownSlotWithCodedError() {
        RegistryException e = assertThrows(RegistryException.class, () -> service.resolveSlot("no-such-slot"));
        assertEquals(CodedEntityLookupService.ERROR_UNKNOWN_SLOT, e.getErrorCode());
        assertEquals(404, e.getHttpStatus());
    }
}
