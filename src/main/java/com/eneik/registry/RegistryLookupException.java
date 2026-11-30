package com.eneik.registry;

import java.util.Objects;

/**
 * Coded failure raised by the registry lookup service.
 *
 * <p>The exception carries only a {@link RegistryErrorCode} and the offending coded identifier.
 * It never carries a real name, file content, or a nested cause that could leak one.
 */
public final class RegistryLookupException extends RuntimeException {

    private final RegistryErrorCode errorCode;
    private final String requestedId;

    public RegistryLookupException(RegistryErrorCode errorCode, String requestedId) {
        super(errorCode.identifier() + ": " + requestedId);
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode");
        this.requestedId = Objects.requireNonNull(requestedId, "requestedId");
    }

    public RegistryErrorCode errorCode() {
        return errorCode;
    }

    public String requestedId() {
        return requestedId;
    }
}
