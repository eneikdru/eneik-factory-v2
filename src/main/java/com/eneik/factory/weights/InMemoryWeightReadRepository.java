package com.eneik.factory.weights;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Storage-agnostic implementation of {@link WeightReadRepository}.
 *
 * <p>Rows are indexed by tier once at construction time, so a query touches only
 * the rows of the requested tier and never scans the whole registry. This keeps
 * the read model usable for a large registry without loading all history rows.
 */
public final class InMemoryWeightReadRepository implements WeightReadRepository {

    private static final Comparator<WeightedEntityRow> BY_WEIGHT_DESC =
            Comparator.comparingDouble(WeightedEntityRow::effectiveWeight)
                    .reversed()
                    .thenComparing(WeightedEntityRow::entityCode);

    private final Map<WeightTier, List<WeightedEntityRow>> rowsByTier;

    public InMemoryWeightReadRepository(List<WeightedEntityRow> rows) {
        Objects.requireNonNull(rows, "rows");
        Map<WeightTier, List<WeightedEntityRow>> index = new EnumMap<>(WeightTier.class);
        for (WeightTier tier : WeightTier.values()) {
            index.put(tier, new ArrayList<>());
        }
        for (WeightedEntityRow row : rows) {
            Objects.requireNonNull(row, "row");
            index.get(row.tier()).add(row);
        }
        for (Map.Entry<WeightTier, List<WeightedEntityRow>> entry : index.entrySet()) {
            entry.getValue().sort(BY_WEIGHT_DESC);
            entry.setValue(List.copyOf(entry.getValue()));
        }
        this.rowsByTier = Map.copyOf(index);
    }

    @Override
    public List<WeightedEntityRow> findByTier(WeightTier tier) {
        Objects.requireNonNull(tier, "tier");
        List<WeightedEntityRow> rows = rowsByTier.get(tier);
        return rows == null ? List.of() : rows;
    }
}
