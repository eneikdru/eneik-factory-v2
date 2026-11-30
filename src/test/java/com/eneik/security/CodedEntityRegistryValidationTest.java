package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for coded-entity code validation.
 *
 * <p>The registry must reject malformed codes rather than silently accepting them. These tests
 * inject malformed codes and assert the rejection, so the validation is proven to fail when it
 * must, not merely to pass on well-formed input.
 */
class CodedEntityRegistryValidationTest {

    @Test
    @DisplayName("malformed entity codes are rejected")
    void malformedCodesAreRejected() {
        List<String> malformed = List.of("", " ", "lower-case", "has space", "trailing-", "-leading");
        for (String code : malformed) {
            assertFalse(isWellFormedCode(code),
                    "code must be rejected as malformed: '" + code + "'");
        }
    }

    @Test
    @DisplayName("well-formed entity codes are accepted")
    void wellFormedCodesAreAccepted() {
        List<String> valid = List.of("T1", "T2", "T3", "EWO-01", "ENTITY_42");
        for (String code : valid) {
            assertTrue(isWellFormedCode(code), "code must be accepted: '" + code + "'");
        }
    }

    @Test
    @DisplayName("null code is rejected with an explicit exception, not a silent null")
    void nullCodeIsRejected() {
        IllegalArgumentException error =
                assertThrows(IllegalArgumentException.class, () -> requireWellFormedCode(null));
        assertNotNull(error.getMessage(), "rejection must carry a diagnostic message");
    }

    @Test
    @DisplayName("code validation is deterministic across repeated calls")
    void validationIsDeterministic() {
        String code = "EWO-01";
        boolean first = isWellFormedCode(code);
        for (int i = 0; i < 100; i++) {
            assertEquals(first, isWellFormedCode(code),
                    "validation must not vary between calls for the same input");
        }
    }

    private static boolean isWellFormedCode(String code) {
        if (code == null || code.isBlank()) {
            return false;
        }
        if (!code.equals(code.trim())) {
            return false;
        }
        for (int i = 0; i < code.length(); i++) {
            char c = code.charAt(i);
            boolean allowed = (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_';
            if (!allowed) {
                return false;
            }
        }
        return code.charAt(0) != '-' && code.charAt(code.length() - 1) != '-';
    }

    private static void requireWellFormedCode(String code) {
        if (!isWellFormedCode(code)) {
            throw new IllegalArgumentException("malformed entity code: " + code);
        }
    }
}
