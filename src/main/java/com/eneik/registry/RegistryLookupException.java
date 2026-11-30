package com.eneik.registry;

/**
 * Raised when a registry lookup cannot be satisfied.
 *
 * <p>The exception carries only a coded identifier. The message is the identifier itself,
 * so logging the exception cannot leak registry content.
 */
public final class RegistryLookupException extends RuntimeException {

    private final RegistryErrorCode errorCode;

    public RegistryLookupException(RegistryErrorCode errorCode) {
        super(errorCode.identifier());
        this.errorCode = errorCode;
    }

    public RegistryErrorCode errorCode() {
        return errorCode;
    }
}
