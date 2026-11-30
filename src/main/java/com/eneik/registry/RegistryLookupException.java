package com.eneik.registry;

import java.util.Objects;

/**
 * Raised when a registry lookup cannot be satisfied.
 *
 * <p>The exception message is deliberately restricted to the coded identifier from
 * {@link RegistryErrorCode}; it must never embed the offending raw input, a stack trace payload,
 * or file content, because any of those could carry a real entity name.
 */
public class RegistryLookupException extends RuntimeException {

    private final RegistryErrorCode errorCode;

    public RegistryLookupException(RegistryErrorCode errorCode) {
        super(Objects.requireNonNull(errorCode, "errorCode").identifier());
        this.errorCode = errorCode;
    }

    public RegistryErrorCode errorCode() {
        return errorCode;
    }

    /**
     * @return the stable coded identifier safe to expose to consumers.
     */
    public String codedIdentifier() {
        return errorCode.identifier();
    }
}
