package com.eneik.factory.weights;

/**
 * Raised when a caller requests a tier that is not part of the weight contract.
 *
 * <p>This is a client error: the tier code is not a member of {@link Tier}. It is mapped
 * to a 400-range response at the API boundary and never silently degraded to an empty
 * result, because an unknown tier and an empty tier are different facts.</p>
 */
public class UnknownTierException extends RuntimeException {

    private final String requestedTier;

    public UnknownTierException(String requestedTier) {
        super("Unknown tier: " + requestedTier);
        this.requestedTier = requestedTier;
    }

    public String getRequestedTier() {
        return requestedTier;
    }
}
