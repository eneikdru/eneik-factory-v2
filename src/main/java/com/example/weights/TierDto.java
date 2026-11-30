package com.example.weights;

import java.util.List;

/**
 * A tier in the weight hierarchy, with its ceiling and the entities it contains.
 */
public record TierDto(
        String id,
        String label,
        double ceiling,
        List<EntityWeightDto> entities) {
}
