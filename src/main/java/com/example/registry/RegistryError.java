package com.example.registry;

/** Coded error identifiers. No message ever carries a real name or file content. */
public enum RegistryError {
    INVALID_CODE(400, "ERR_INVALID_CODE"),
    INVALID_SLOT(400, "ERR_INVALID_SLOT"),
    UNKNOWN_CODE(404, "ERR_UNKNOWN_CODE"),
    UNKNOWN_SLOT(404, "ERR_UNKNOWN_SLOT"),
    REGISTRY_UNAVAILABLE(503, "ERR_REGISTRY_UNAVAILABLE");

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
