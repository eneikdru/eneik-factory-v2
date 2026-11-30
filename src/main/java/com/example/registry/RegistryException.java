package com.example.registry;

/** Carries only a coded identifier; never a stack-trace-bearing payload. */
public class RegistryException extends RuntimeException {

    private final RegistryErrorCode errorCode;

    public RegistryException(RegistryErrorCode errorCode) {
        super(errorCode.name());
        this.errorCode = errorCode;
    }

    public RegistryErrorCode errorCode() {
        return errorCode;
    }
}
