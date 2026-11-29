package com.eneik.generated.retrieval;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One stored retrieval decision: which slot was selected, where the ranker placed it, and the
 * effective weight the ranker used. Immutable, and self-validating - an invalid selection cannot
 * exist, so it cannot be persisted (Russell: type discipline at the storage boundary; Martin-Lof:
 * the constructor is the proof of validity).
 *
 * @param slotId          anonymised slot identifier, {@code SLOT-00} .. {@code SLOT-12}
 * @param rankPosition    zero-based position the ranker assigned, kept for deterministic ties
 * @param effectiveWeight weight actually applied, {@code min(max_weight, base_weight * multiplier)}
 */
public record RetrievalSelection(String slotId, int rankPosition, double effectiveWeight) {

    /** Canonical form of the anonymised slot ids defined by the product brief. */
    public static final String SLOT_ID_REGEX = "SLOT-(0[0-9]|1[0-2])";

    private static final Pattern SLOT_ID = Pattern.compile(SLOT_ID_REGEX);

    public RetrievalSelection {
        Objects.requireNonNull(slotId, "slotId");
        if (!SLOT_ID.matcher(slotId).matches()) {
            throw new IllegalArgumentException("slotId must match " + SLOT_ID_REGEX + " but was '" + slotId + "'");
        }
        if (rankPosition < 0) {
            throw new IllegalArgumentException("rankPosition must be >= 0 but was " + rankPosition);
        }
        if (!Double.isFinite(effectiveWeight)) {
            throw new IllegalArgumentException("effectiveWeight must be finite but was " + effectiveWeight);
        }
        if (effectiveWeight < 0.0d) {
            throw new IllegalArgumentException("effectiveWeight must be >= 0 but was " + effectiveWeight);
        }
    }
}
