package com.eneik.registry;

/**
 * Stable, coded error identifiers for registry lookups.
 *
 * <p>These identifiers are the only error surface exposed to consumers: they never carry a
 * stack trace, file content, or any value that could reconstruct a real entity name.
 */
public enum RegistryErrorCode {

    /** The supplied code was syntactically invalid (e.g. blank or wrong shape). */
    MALFORMED_CODE("REG-400-MALFORMED-CODE"),

    /** The supplied slot identifier was syntactically invalid. */
    MALFORMED_SLOT("REG-400-MALFORMED-SLOT"),

    /** No entity is registered under the supplied code. */
    UNKNOWN_CODE("REG-404-UNKNOWN-CODE"),

    /** No slot is registered under the supplied slot identifier. */
    UNKNOWN_SLOT("REG-404-UNKNOWN-SLOT");

    private final String identifier;

    RegistryErrorCode(String identifier) {
        this.identifier = identifier;
    }

    /**
     * @return the stable coded identifier safe to expose to consumers.
     */
    public String identifier() {
        return identifier;
    }
}
