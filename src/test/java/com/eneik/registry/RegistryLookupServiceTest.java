package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class RegistryLookupServiceTest {

    private static RegistryLookupService service() {
        return RegistryLookupService.fromLines(List.of(
                "ENT-042\tSLOT-ALPHA\tT3\t5.0\t8.0",
                "ENT-043\tSLOT-ALPHA\tT2\t2.5\t4.0",
                "ENT-044\tSLOT-ALPHA\tT1\t1.0\t1.5",
                "ENT-101\tSLOT-BETA\tT2\t2.5\t4.0"));
    }

    @Test
    void resolvesKnownCodeToOwningSlot() {
        RegistryEntry entry = service().resolveCode("ENT-042");
        assertEquals("ENT-042", entry.code());
        assertEquals("SLOT-ALPHA", entry.slot());
        assertEquals("T3", entry.kind());
    }

    @Test
    void unknownCodeYieldsCodedNotFound() {
        RegistryLookupException failure = assertThrows(RegistryLookupException.class,
                () -> service().resolveCode("ENT-999"));
        assertEquals(RegistryErrorCode.UNKNOWN_CODE, failure.errorCode());
        assertEquals("REG-404-UNKNOWN-CODE", failure.getMessage());
    }

    @Test
    void malformedCodeYieldsCodedBadRequest() {
        RegistryLookupException failure = assertThrows(RegistryLookupException.class,
                () -> service().resolveCode("not a code"));
        assertEquals(RegistryErrorCode.MALFORMED_CODE, failure.errorCode());
        assertEquals("REG-400-MALFORMED-CODE", failure.getMessage());
    }

    @Test
    void slotResolvesAllMembersInStableOrder() {
        List<String> codes = service().resolveSlot("SLOT-ALPHA");
        assertEquals(List.of("ENT-042", "ENT-043", "ENT-044"), codes);
        assertEquals(codes, service().resolveSlot("SLOT-ALPHA"));
    }

    @Test
    void unknownSlotYieldsCodedNotFound() {
        RegistryLookupException failure = assertThrows(RegistryLookupException.class,
                () -> service().resolveSlot("SLOT-MISSING"));
        assertEquals(RegistryErrorCode.UNKNOWN_SLOT, failure.errorCode());
    }

    @Test
    void blankSlotYieldsCodedBadRequest() {
        RegistryLookupException failure = assertThrows(RegistryLookupException.class,
                () -> service().resolveSlot("  "));
        assertEquals(RegistryErrorCode.MALFORMED_SLOT, failure.errorCode());
    }

    @Test
    void t1NeverExceedsItsCeilingUnderAnyMultiplier() {
        RegistryEntry t1 = service().resolveCode("ENT-044");
        for (double multiplier = 0.0d; multiplier <= 100.0d; multiplier += 0.5d) {
            assertTrue(t1.effectiveWeight(multiplier) <= 1.5d,
                    "T1 exceeded ceiling at multiplier " + multiplier);
        }
    }

    @Test
    void effectiveWeightIsClampedToMax() {
        RegistryEntry t3 = service().resolveCode("ENT-042");
        assertEquals(8.0d, t3.effectiveWeight(10.0d), 1e-9);
        assertEquals(5.0d, t3.effectiveWeight(1.0d), 1e-9);
    }

    @Test
    void duplicateCodeIsRejected() {
        assertThrows(IllegalStateException.class, () -> RegistryLookupService.fromLines(List.of(
                "ENT-042\tSLOT-ALPHA\tT3\t5.0\t8.0",
                "ENT-042\tSLOT-BETA\tT2\t2.5\t4.0")));
    }

    @Test
    void wellFormedCodeCheck() {
        assertTrue(RegistryLookupService.isWellFormedCode("ENT-042"));
        assertFalse(RegistryLookupService.isWellFormedCode("ENT-42"));
        assertFalse(RegistryLookupService.isWellFormedCode(null));
    }
}
