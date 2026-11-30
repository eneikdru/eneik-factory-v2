package com.eneik.registry;

/** Deterministic failure raised when the entity registry or tier table is invalid. */
public class RegistryValidationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public RegistryValidationException(String message) {
        super(message);
    }
}
