package com.eneik.registry;

/**
 * Raised when a registry lookup cannot be satisfied.
 *
 * <p>Carries only a coded identifier; the message is the code itself so no
 * real-name-bearing detail can escape through exception text.
 */
public class RegistryException extends RuntimeException {

    private final RegistryErrorCode errorCode;

    public RegistryException(RegistryErrorCode errorCode) {
        super(errorCode.name());
        this.errorCode = errorCode;
    }

    public RegistryErrorCode getErrorCode() {
        return errorCode;
    }
}
