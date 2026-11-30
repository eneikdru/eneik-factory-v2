package com.eneik.factory.weight;

/**
 * Enumerates the typed reasons an effective weight computation can be rejected.
 */
public enum WeightValidationError {

    MISSING_MULTIPLIER,
    NEGATIVE_MULTIPLIER,
    MISSING_TIER
}
