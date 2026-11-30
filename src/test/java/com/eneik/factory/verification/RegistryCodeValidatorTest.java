package com.eneik.factory.verification;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class RegistryCodeValidatorTest {

    private final RegistryCodeValidator validator =
            new RegistryCodeValidator(Set.of("deadbeefcafebabe0123456789abcdef"));

    @Test
    void acceptsWellFormedCode() {
        assertTrue(validator.isValid("T3_ENTITY"));
    }

    @Test
    void rejectsBlankAndNull() {
        assertFalse(validator.isValid(null));
        assertFalse(validator.isValid("   "));
    }

    @Test
    void rejectsLowercaseAndMalformed() {
        assertFalse(validator.isValid("t3_entity"));
        assertFalse(validator.isValid("3_ENTITY"));
        assertFalse(validator.isValid("T3-ENTITY"));
    }

    @Test
    void rejectsBlockedHashAsCode() {
        assertFalse(validator.isValid("deadbeefcafebabe0123456789abcdef"));
    }
}
