package com.eneik.factory.retrieval;

import java.time.Instant;

/**
 * One entry of the retrieval run history, ordered newest first.
 *
 * @param runId          generated run id
 * @param runKey         stable caller-supplied run key
 * @param status         COMPLETED or DEGRADED
 * @param createdAt      creation timestamp, used for the stable sort
 */
public record RetrievalRunSummary(
        long runId,
        String runKey,
        String status,
        Instant createdAt) {
}
