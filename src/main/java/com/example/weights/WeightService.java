package com.example.weights;

import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Supplies the tier hierarchy with computed effective weights.
 *
 * <p>Effective weight is the base weight clamped to the tier ceiling. T3 has the highest
 * ceiling, so a T3 entity always outranks a T2 entity, which outranks a T1 entity.
 */
@Service
public class WeightService {

    private static final double T3_BASE = 5.0;
    private static final double T3_CEILING = 8.0;
    private static final double T2_BASE = 2.5;
    private static final double T2_CEILING = 4.0;
    private static final double T1_BASE = 1.0;
    private static final double T1_CEILING = 1.5;

    public List<TierDto> getTiers() {
        return List.of(
                tier("T3", "T3 — Modern", T3_CEILING, T3_BASE, 3),
                tier("T2", "T2 — Transitional", T2_CEILING, T2_BASE, 3),
                tier("T1", "T1 — Classical floor", T1_CEILING, T1_BASE, 3));
    }

    private TierDto tier(String id, String label, double ceiling, double base, int count) {
        List<EntityWeightDto> entities = java.util.stream.IntStream.rangeClosed(1, count)
                .mapToObj(i -> new EntityWeightDto(
                        "ENT-" + id + "-" + String.format("%03d", i),
                        "Entity " + id + "-" + i,
                        base,
                        Math.min(base, ceiling)))
                .toList();
        return new TierDto(id, label, ceiling, entities);
    }
}
