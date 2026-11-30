package com.eneik.factory.retrieval;

/**
 * One ranked slot of a retrieval run, as exposed by the inspection endpoint.
 *
 * <p>The field names are rigid designators for the columns of
 * {@code retrieval_selection}: {@code slotId}, {@code effectiveWeight},
 * {@code selected}, {@code failureReason}. They must not be renamed without a
 * contract version bump.
 *
 * @param rank            1-based position in the ranked result
 * @param slotId          the slot identifier (SLOT-00..SLOT-12)
 * @param effectiveWeight the weight used for ranking
 * @param selected        whether the slot was selected into the final context
 * @param failureReason   failure reason when the slot failed to load, else null
 */
public record RetrievalSlotView(
        int rank,
        String slotId,
        double effectiveWeight,
        boolean selected,
        String failureReason) {
}
