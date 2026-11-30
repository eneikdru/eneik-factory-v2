package com.eneik.factory.weights;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP boundary for the operator weight read model.
 *
 * <p>Wire contract (see docs/api/weights-contract.md):</p>
 * <ul>
 *   <li>{@code GET /api/weights/{tier}} returns one tier's view, entities sorted
 *       by effective weight descending. An existing tier with no entities
 *       returns an empty {@code entities} array with the tier echoed.</li>
 *   <li>{@code GET /api/weights} returns every tier, grouped by tier.</li>
 *   <li>An unknown tier returns HTTP 400 with a contract-conformant error body.</li>
 * </ul>
 *
 * <p>This controller carries no weight logic of its own: it delegates to
 * {@link WeightReadModelService} so the tier filter is pushed down to the
 * repository and no full-history scan happens here.</p>
 */
@RestController
@RequestMapping("/api/weights")
public class WeightReadModelController {

    private final WeightReadModelService readModelService;

    public WeightReadModelController(WeightReadModelService readModelService) {
        this.readModelService = readModelService;
    }

    @GetMapping
    public Map<String, Object> allTiers() {
        Map<Tier, TierWeightView> views = readModelService.viewForAllTiers();
        List<Map<String, Object>> tiers = new ArrayList<>();
        for (TierWeightView view : views.values()) {
            tiers.add(toWire(view));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tiers", tiers);
        return body;
    }

    @GetMapping("/{tier}")
    public Map<String, Object> tier(@PathVariable("tier") String tier) {
        return toWire(readModelService.viewForTier(tier));
    }

    @ExceptionHandler(UnknownTierException.class)
    public ResponseEntity<Map<String, Object>> unknownTier(UnknownTierException ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", "unknown_tier");
        body.put("requestedTier", ex.requestedTier());
        body.put("message", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    private static Map<String, Object> toWire(TierWeightView view) {
        List<Map<String, Object>> entities = new ArrayList<>();
        for (WeightedEntity entity : view.entities()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("entityId", entity.entityId());
            item.put("tier", entity.tier().name());
            item.put("effectiveWeight", entity.effectiveWeight());
            entities.add(item);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tier", view.tier().name());
        body.put("entities", entities);
        return body;
    }
}
