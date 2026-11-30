package com.eneik.factory.weights;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Transport-agnostic controller for the operator weight-inspection endpoint.
 *
 * <p>It produces a plain response envelope so it can be wired to any HTTP framework without
 * changing the contract. Unknown tiers yield a 400-range error envelope.</p>
 */
public final class WeightController {

    private final WeightQueryService service;

    public WeightController(WeightQueryService service) {
        this.service = service;
    }

    /**
     * Handles a single-tier query.
     *
     * @param tierDesignator the raw tier identifier from the request
     * @return a response envelope with status 200 or 400
     */
    public WeightResponse queryTier(String tierDesignator) {
        Optional<TierWeights> result = service.queryTier(tierDesignator);
        if (result.isEmpty()) {
            return WeightResponse.badRequest(
                    "UNKNOWN_TIER",
                    "Unknown tier designator: " + tierDesignator);
        }
        TierWeights weights = result.get();
        List<Map<String, Object>> entities = new ArrayList<>();
        for (WeightedEntity entity : weights.entities()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("entityId", entity.entityId());
            row.put("tier", entity.tier().name());
            row.put("effectiveWeight", entity.effectiveWeight());
            entities.add(row);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tier", weights.tier().name());
        body.put("entities", entities);
        return WeightResponse.ok(body);
    }

    /**
     * Handles an all-tiers query.
     */
    public WeightResponse queryAll() {
        WeightReadModel model = service.queryAll();
        Map<String, Object> body = new LinkedHashMap<>();
        for (Map.Entry<Tier, List<WeightedEntity>> entry : model.allTiers().entrySet()) {
            List<Map<String, Object>> entities = new ArrayList<>();
            for (WeightedEntity entity : entry.getValue()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("entityId", entity.entityId());
                row.put("tier", entity.tier().name());
                row.put("effectiveWeight", entity.effectiveWeight());
                entities.add(row);
            }
            body.put(entry.getKey().name(), entities);
        }
        return WeightResponse.ok(body);
    }
}
