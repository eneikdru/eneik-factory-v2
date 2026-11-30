package com.example.registry;

/**
 * Thrown when catalogue ingestion fails validation.
 * The message names only the code or file offset, never a real entity name.
 */
public class RegistryException extends RuntimeException {

    private final RegistryError error;

    public RegistryException(RegistryError error, String message) {
        super(message);
        this.error = error;
    }

    public RegistryException(RegistryError error, String message, Throwable cause) {
        super(message, cause);
        this.error = error;
    }

    public RegistryError getError() {
        return error;
    }
}
