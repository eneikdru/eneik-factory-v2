package com.example.registry;

/**
 * Raised when an ontology catalogue violates the ingestion contract.
 *
 * <p>The message is deliberately machine-readable: it is the error code plus a
 * single locator (a code or a file offset). Real names are never included.
 */
public class RegistryException extends RuntimeException {

    private final RegistryError error;
    private final String locator;

    public RegistryException(RegistryError error, String locator) {
        super(error.name() + " " + locator);
        this.error = error;
        this.locator = locator;
    }

    public RegistryError getError() {
        return error;
    }

    public String getLocator() {
        return locator;
    }
}
