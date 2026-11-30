package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.ontology.registry.OntologyRegistryService;
import java.util.List;
import org.junit.jupiter.api.Test;

class CodedEntityLookupServiceTest {

    private final CodedEntityLookupService service =
            new CodedEntityLookupService(new OntologyRegistryService());

    @Test
    void resolvesKnownCodeToOwningSlotWithoutRealNameField() {
        CodedLookupResult result = service.resolveCode("ENT-042");

        assertTrue(result.isFound());
        assertEquals(200, result.httpStatus());
        CodedEntityView view = result.entity().orElseThrow();
        assertEquals("ENT-042", view.code());
        assertEquals("SLOT-05", view.slot());
        assertEquals(1.0d, view.baseWeight(), 0.0d);
        assertEquals(1.5d, view.maxWeight(), 0.0d);
        assertFalse(view.toString().toLowerCase().contains("name"));
    }

    @Test
    void unknownCodeYieldsCoded404() {
        CodedLookupResult result = service.resolveCode("ENT-999");

        assertFalse(result.isFound());
        assertEquals(404, result.httpStatus());
        assertEquals(CodedEntityLookupService.ERROR_ENTITY_NOT_FOUND, result.errorCode().orElseThrow());
        assertTrue(result.entity().isEmpty());
    }

    @Test
    void malformedCodeYieldsCoded400() {
        CodedLookupResult result = service.resolveCode("not-a-code");

        assertFalse(result.isFound());
        assertEquals(400, result.httpStatus());
        assertEquals(CodedEntityLookupService.ERROR_CODE_MALFORMED, result.errorCode().orElseThrow());
    }

    @Test
    void nullCodeYieldsCoded400() {
        CodedLookupResult result = service.resolveCode(null);

        assertFalse(result.isFound());
        assertEquals(400, result.httpStatus());
        assertEquals(CodedEntityLookupService.ERROR_CODE_MALFORMED, result.errorCode().orElseThrow());
    }

    @Test
    void resolvesSlotToStableSortedMemberCodes() {
        CodedLookupResult result = service.resolveSlot("SLOT-05");

        assertTrue(result.isFound());
        assertEquals(200, result.httpStatus());
        assertEquals("SLOT-05", result.slot().orElseThrow());
        List<String> codes = result.memberCodes();
        assertEquals(List.of("ENT-036", "ENT-037", "ENT-038", "ENT-039", "ENT-040", "ENT-041", "ENT-042"), codes);
        assertEquals(codes, service.resolveSlot("SLOT-05").memberCodes());
    }

    @Test
    void unknownSlotYieldsCoded404() {
        CodedLookupResult result = service.resolveSlot("SLOT-99");

        assertFalse(result.isFound());
        assertEquals(404, result.httpStatus());
        assertEquals(CodedEntityLookupService.ERROR_SLOT_NOT_FOUND, result.errorCode().orElseThrow());
    }

    @Test
    void malformedSlotYieldsCoded400() {
        CodedLookupResult result = service.resolveSlot("SLOT-5");

        assertFalse(result.isFound());
        assertEquals(400, result.httpStatus());
        assertEquals(CodedEntityLookupService.ERROR_CODE_MALFORMED, result.errorCode().orElseThrow());
    }
}
