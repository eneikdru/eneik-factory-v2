package com.example.registry;

/** Carries only a coded error identifier; never a stack trace or file content. */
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
