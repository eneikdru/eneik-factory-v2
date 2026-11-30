package com.example.registry;

/**
 * Coded error identifiers. These are the only error surface exposed to callers;
 * no stack trace or file content is ever attached.
 */
public enum RegistryError {
    MALFORMED_CODE(400, "REGISTRY_MALFORMED_CODE"),
    MALFORMED_SLOT(400, "REGISTRY_MALFORMED_SLOT"),
    UNKNOWN_CODE(404, "REGISTRY_UNKNOWN_CODE"),
    UNKNOWN_SLOT(404, "REGISTRY_UNKNOWN_SLOT");

    private final int httpStatus;
    private final String identifier;

    RegistryError(int httpStatus, String identifier) {
        this.httpStatus = httpStatus;
        this.identifier = identifier;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public String identifier() {
        return identifier;
    }
}
