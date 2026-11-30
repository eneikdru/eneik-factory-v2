package com.eneik.inspector;

import java.util.List;
import java.util.Objects;

/**
 * Backend entry point for retrieval inspection.
 *
 * <p>Authorization is checked before any store read, so an unauthenticated
 * caller never causes run data to be loaded. Unknown run ids raise
 * {@link RetrievalRunNotFoundException}, which the transport layer maps to a
 * 404-range contract-conformant response.
 */
public class RetrievalInspectionController {

    /** Default tie-break description returned with every run. */
    public static final String TIE_BREAK_DESCRIPTION =
            "descending effective_weight, then ascending slot_index";

    /** Upper bound applied to history limits to keep responses bounded. */
    public static final int MAX_HISTORY_LIMIT = 200;

    private final RetrievalInspectionStore store;

    public RetrievalInspectionController(RetrievalInspectionStore store) {
        this.store = Objects.requireNonNull(store, "store");
    }

    /**
     * @param authenticated whether the caller presented a valid credential.
     * @param runId the run to inspect.
     * @return the ranked slots with weights and the tie-break description.
     */
    public RetrievalRunView getRun(boolean authenticated, String runId) {
        requireAuthenticated(authenticated);
        Objects.requireNonNull(runId, "runId");
        return store.findRun(runId)
                .orElseThrow(() -> new RetrievalRunNotFoundException(runId));
    }

    /**
     * @param authenticated whether the caller presented a valid credential.
     * @param limit requested maximum number of runs; clamped to
     *              {@code [1, MAX_HISTORY_LIMIT]}.
     * @return at most {@code limit} runs in stable order.
     */
    public List<RetrievalRunView> getHistory(boolean authenticated, int limit) {
        requireAuthenticated(authenticated);
        int effectiveLimit = Math.max(1, Math.min(limit, MAX_HISTORY_LIMIT));
        return store.findRecentRuns(effectiveLimit);
    }

    private static void requireAuthenticated(boolean authenticated) {
        if (!authenticated) {
            throw new UnauthenticatedCallerException();
        }
    }
}
