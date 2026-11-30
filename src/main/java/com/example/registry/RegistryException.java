package com.example.registry;

/**
 * Carries only a coded error identifier. The message is the identifier itself so
 * that no real name can leak through exception text.
 */
public class RegistryException extends RuntimeException {

    private final RegistryError error;

    public RegistryException(RegistryError error) {
        super(error.identifier());
        this.error = error;
    }

    public RegistryError error() {
        return error;
    }
}
