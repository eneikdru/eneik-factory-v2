package com.eneik.factory.weights;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP boundary for the operator weight read model.
 *
 * <p>Implements the read side of {@code docs/api/effective-weights.openapi.yaml}:
 * {@code GET /v1/weights} and {@code GET /v1/weights/{entityId}}. The controller
 * is a thin adapter: all grouping, ordering and tier resolution live in
 * {@link WeightReadModelService} and {@link Tier}.</p>
 *
 * <p>Rigid designators (BARCAN-TAG-02): the wire names {@code T1}/{@code T2}/{@code T3}
 * and the error code {@code unknown_tier} are fixed by the published contract and
 * are not redefined here.</p>
 */
@RestController
@RequestMapping(path = "/v1/weights", produces = MediaType.APPLICATION_JSON_VALUE)
public class WeightReadModelController {

    private final WeightReadModelService service;

    public WeightReadModelController(WeightReadModelService service) {
        this.service = service;
    }

    /**
     * Lists effective weights, optionally restricted to a single tier.
     *
     * <p>When {@code tier} is omitted every tier is returned, grouped by tier.
     * When {@code tier} is present only that tier is returned, echoed back even
     * if it has no entities.</p>
     */
    @GetMapping
    public Map<String, Object> list(@RequestParam(name = "tier", required = false) String tier) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (tier == null) {
            Map<Tier, TierWeightView> all = service.viewForAllTiers();
            List<Map<String, Object>> tiers = new ArrayList<>();
            for (TierWeightView view : all.values()) {
                tiers.add(toTierPayload(view));
            }
            body.put("tiers", tiers);
            return body;
        }
        TierWeightView view = service.viewForTier(tier);
        body.put("tiers", List.of(toTierPayload(view)));
        return body;
    }

    /**
     * Reads the effective weight of a single coded entity.
     *
     * <p>The read model is tier-oriented, so the entity is located by scanning
     * the tier views. This is bounded by the number of tiers (three), not by the
     * size of the registry history.</p>
     */
    @GetMapping(path = "/{entityId}")
    public Map<String, Object> getOne(@PathVariable("entityId") String entityId) {
        for (TierWeightView view : service.viewForAllTiers().values()) {
            for (WeightedEntity entity : view.entities()) {
                if (entity.entityId().equals(entityId)) {
                    return toEntityPayload(entity);
                }
            }
        }
        throw new EntityNotFoundException(entityId);
    }

    private static Map<String, Object> toTierPayload(TierWeightView view) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tier", view.tier().name());
        List<Map<String, Object>> entities = new ArrayList<>();
        for (WeightedEntity entity : view.entities()) {
            entities.add(toEntityPayload(entity));
        }
        payload.put("entities", entities);
        return payload;
    }

    private static Map<String, Object> toEntityPayload(WeightedEntity entity) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("entity_id", entity.entityId());
        payload.put("tier", entity.tier().name());
        payload.put("base_weight", entity.tier().baseWeight());
        payload.put("max_weight", entity.tier().ceiling());
        payload.put("effective_weight", entity.effectiveWeight());
        return payload;
    }
}
