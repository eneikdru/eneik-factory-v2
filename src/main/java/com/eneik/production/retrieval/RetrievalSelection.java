package com.eneik.production.retrieval;

import java.util.Objects;

/**
 * A single selected slot within a retrieval run.
 *
 * @param slotId          selected slot identifier
 * @param effectiveWeight effective weight used for ranking
 */
public record RetrievalSelection(String slotId, double effectiveWeight) {

    public RetrievalSelection {
        Objects.requireNonNull(slotId, "slotId");
    }
}
