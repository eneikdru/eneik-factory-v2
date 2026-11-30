package com.eneik.registry;

/**
 * Coded error identifiers for registry lookups.
 *
 * <p>Every failure surfaced by the registry is expressed as one of these fixed codes. Callers
 * receive a stable, machine-readable identifier instead of a free-text message, so no stack trace
 * or file content that could carry a real name ever reaches a response body.
 */
public enum RegistryErrorCode {

    /** The supplied code is syntactically invalid (empty, wrong shape, out of range). */
    MALFORMED_CODE("REG-400-MALFORMED-CODE"),

    /** The supplied code is well-formed but no entity or slot is registered under it. */
    UNKNOWN_CODE("REG-404-UNKNOWN-CODE");

    private final String identifier;

    RegistryErrorCode(String identifier) {
        this.identifier = identifier;
    }

    /**
     * Returns the stable coded identifier, e.g. {@code REG-404-UNKNOWN-CODE}.
     */
    public String identifier() {
        return identifier;
    }

    @Override
    public String toString() {
        return identifier;
    }
}
