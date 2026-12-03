package com.eneik.factory.weights;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only HTTP boundary for the operator effective-weights read model.
 */
@RestController
@RequestMapping(path = "/api/v1/weights", produces = MediaType.APPLICATION_JSON_VALUE)
public class WeightReadModelController {

    private final WeightReadModelService service;

    public WeightReadModelController(WeightReadModelService service) {
        this.service = Objects.requireNonNull(service, "service");
    }

    /**
     * Returns effective weights either for a single requested tier or grouped
     * across all tiers when {@code tier} is omitted.
     */
    @GetMapping
    public ResponseEntity<?> listWeights(@RequestParam(name = "tier", required = false) String tier) {
        if (tier != null) {
            TierWeightView view = service.viewForTier(tier);
            return ResponseEntity.ok(toTierViewDto(view));
        }
        Map<Tier, TierWeightView> allTiers = service.viewForAllTiers();
        Map<Tier, TierViewDto> grouped = new EnumMap<>(Tier.class);
        for (Map.Entry<Tier, TierWeightView> entry : allTiers.entrySet()) {
            grouped.put(entry.getKey(), toTierViewDto(entry.getValue()));
        }
        return ResponseEntity.ok(new AllTiersViewDto(grouped));
    }

    @ExceptionHandler(UnknownTierException.class)
    public ResponseEntity<ErrorDto> handleUnknownTier(UnknownTierException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorDto("UNKNOWN_TIER", ex.getMessage(), "tier"));
    }

    private static TierViewDto toTierViewDto(TierWeightView view) {
        List<WeightedEntityDto> entities = view.entities().stream()
                .map(e -> new WeightedEntityDto(e.entityId(), e.tier(), e.effectiveWeight()))
                .toList();
        return new TierViewDto(view.tier(), entities);
    }

    public record AllTiersViewDto(Map<Tier, TierViewDto> tiers) {
    }

    public record TierViewDto(Tier tier, List<WeightedEntityDto> entities) {
    }

    public record WeightedEntityDto(String entityId, Tier tier, double effectiveWeight) {
    }

    public record ErrorDto(String code, String message, String field) {
    }
}
