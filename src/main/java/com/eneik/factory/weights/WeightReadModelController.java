package com.eneik.factory.weights;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.dao.DataAccessException;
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
     * Queries effective weights for a single tier when {@code tier} is provided,
     * or grouped across all tiers when {@code tier} is omitted.
     */
    @GetMapping
    public ResponseEntity<Object> getWeights(
            @RequestParam(name = "tier", required = false) String tier) {
        if (tier != null) {
            TierWeightView view = service.viewForTier(tier);
            return ResponseEntity.ok(toTierResponse(view));
        }

        Map<Tier, TierWeightView> grouped = service.viewForAllTiers();
        List<TierWeightResponse> tiers = new ArrayList<>(grouped.size());
        for (Tier t : new Tier[] {Tier.T3, Tier.T2, Tier.T1}) {
            TierWeightView view = grouped.get(t);
            if (view != null) {
                tiers.add(toTierResponse(view));
            }
        }
        return ResponseEntity.ok(new AllTiersWeightResponse(tiers));
    }

    @ExceptionHandler(UnknownTierException.class)
    public ResponseEntity<ErrorResponse> handleUnknownTier(UnknownTierException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponse("UNKNOWN_TIER", ex.getMessage(), "tier"));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ErrorResponse> handleDatastoreUnavailable(DataAccessException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ErrorResponse(
                        "DATASTORE_UNAVAILABLE",
                        "Weight datastore is temporarily unavailable.",
                        null));
    }

    private static TierWeightResponse toTierResponse(TierWeightView view) {
        List<WeightEntryResponse> items = view.entities().stream()
                .map(entity -> new WeightEntryResponse(
                        entity.entityId(),
                        entity.tier().name(),
                        entity.tier().baseWeight(),
                        entity.tier().ceiling(),
                        entity.effectiveWeight()))
                .toList();
        return new TierWeightResponse(view.tier().name(), items);
    }

    /** Single-tier response envelope echoing the tier and sorted items. */
    public record TierWeightResponse(
            @JsonProperty("tier") String tier,
            @JsonProperty("items") List<WeightEntryResponse> items) {
    }

    /** Multi-tier response envelope grouped by tier. */
    public record AllTiersWeightResponse(
            @JsonProperty("tiers") List<TierWeightResponse> tiers) {
    }

    /** Read-model item for a coded entity. */
    public record WeightEntryResponse(
            @JsonProperty("entity_id") String entityId,
            @JsonProperty("tier") String tier,
            @JsonProperty("base_weight") double baseWeight,
            @JsonProperty("max_weight") double maxWeight,
            @JsonProperty("effective_weight") double effectiveWeight) {
    }

    /** Contract-conformant error envelope. */
    public record ErrorResponse(
            @JsonProperty("code") String code,
            @JsonProperty("message") String message,
            @JsonProperty("field") String field) {
    }
}
