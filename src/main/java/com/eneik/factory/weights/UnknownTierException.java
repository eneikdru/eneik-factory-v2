package com.eneik.factory.weights;

/**
 * Raised when a request names a tier that is not part of the weight hierarchy.
 *
 * <p>This is a client contract violation and must surface as a 400-range error at the
 * API boundary, never as an empty result.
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
