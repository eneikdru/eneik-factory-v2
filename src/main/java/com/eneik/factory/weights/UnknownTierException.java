package com.eneik.factory.weights;

/**
 * Raised when a request names a tier that is not part of the three-tier hierarchy.
 *
 * <p>Contract: this is a client error (400-range), never a 500. The API boundary maps it
 * to a 400 Bad Request with the offending tier echoed in the error body.
 */
public class UnknownTierException extends RuntimeException {

    private final String requestedTier;

    public UnknownTierException(String requestedTier) {
        super("Unknown tier: " + requestedTier);
        this.requestedTier = requestedTier;
    }

    public String requestedTier() {
        return requestedTier;
    }
}
