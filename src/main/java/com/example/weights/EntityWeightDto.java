package com.example.weights;

/**
 * An entity with its base weight and the effective weight computed for the current tier.
 */
public record EntityWeightDto(
        String id,
        String label,
        double baseWeight,
        double effectiveWeight) {
}
