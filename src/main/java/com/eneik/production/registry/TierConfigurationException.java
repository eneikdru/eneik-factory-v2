package com.eneik.production.registry;

/**
 * Raised when the tier configuration contradicts its invariants, or when an entity cannot be
 * ingested because its tier or weights are invalid.
 */
public class TierConfigurationException extends RuntimeException {

    public TierConfigurationException(String message) {
        super(message);
    }
}
