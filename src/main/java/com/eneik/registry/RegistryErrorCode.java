package com.eneik.registry;

/**
 * Coded error identifiers returned by the registry lookup service.
 *
 * <p>Errors are identified by code only. No message ever carries a stack trace, a file
 * path, or any registry content, because any of those could carry a real name.
 */
public enum RegistryErrorCode {

    MALFORMED_CODE("REG-400-MALFORMED-CODE"),
    MALFORMED_SLOT("REG-400-MALFORMED-SLOT"),
    UNKNOWN_CODE("REG-404-UNKNOWN-CODE"),
    UNKNOWN_SLOT("REG-404-UNKNOWN-SLOT");

    private final String identifier;

    RegistryErrorCode(String identifier) {
        this.identifier = identifier;
    }

    public String identifier() {
        return identifier;
    }
}
