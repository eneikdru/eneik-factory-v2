package com.eneik.registry;

/**
 * Coded error identifiers returned by the registry lookup service.
 *
 * <p>Every failure mode is expressed as a stable code, never as a free-form message that could
 * carry a real name or a stack trace. The code is the contract; the human-readable text is
 * deliberately generic.
 */
public enum RegistryErrorCode {

    /** The requested code is syntactically valid but not present in the registry. */
    ENTITY_NOT_FOUND("REG-404-ENTITY"),

    /** The requested slot is syntactically valid but not present in the registry. */
    SLOT_NOT_FOUND("REG-404-SLOT"),

    /** The requested code does not match the expected coded identifier shape. */
    MALFORMED_CODE("REG-400-CODE"),

    /** The requested slot does not match the expected coded slot shape. */
    MALFORMED_SLOT("REG-400-SLOT");

    private final String identifier;

    RegistryErrorCode(String identifier) {
        this.identifier = identifier;
    }

    public String identifier() {
        return identifier;
    }
}
