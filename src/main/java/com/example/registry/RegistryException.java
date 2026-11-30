package com.example.registry;

/**
 * Coded registry failure. Carries only a coded identifier and a fixed message; never a stack trace
 * fragment, file path, or any value that could carry a real name.
 */
public final class RegistryException extends RuntimeException {

    private final RegistryError error;
    private final String errorIdentifier;

    public RegistryException(RegistryError error, String errorIdentifier) {
        super(errorIdentifier);
        this.error = error;
        this.errorIdentifier = errorIdentifier;
    }

    public RegistryError error() {
        return error;
    }

    public String errorIdentifier() {
        return errorIdentifier;
    }
}
