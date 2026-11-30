package com.eneik.factory.retrieval;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Application service for the retrieval inspection slice.
 *
 * <p>Responsibilities are deliberately narrow: validate the request shape,
 * delegate to the repository, and attach the tie-break description. No
 * persistence or HTTP concerns leak into this class.
 */
public final class RetrievalInspectionService {

    /**
     * Rigid description of the ordering rule. The same string is returned by
     * the API and documented in the OpenAPI contract; it must not drift.
     */
    public static final String TIE_BREAK =
            "effective_weight DESC, base_weight DESC, entity_code ASC, slot_code ASC";

    public static final int DEFAULT_HISTORY_LIMIT = 20;
    public static final int MAX_HISTORY_LIMIT = 100;

    private final RetrievalInspectionRepository repository;

    public RetrievalInspectionService(RetrievalInspectionRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /**
     * Returns the ranked slots of a run.
     *
     * @throws RunNotFoundException when the run id is unknown
     */
    public RetrievalInspectionResponse inspect(String runId) {
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("runId must not be blank");
        }
        Optional<List<RankedSlotView>> slots = repository.findRankedSlots(runId);
        if (slots.isEmpty()) {
            throw new RunNotFoundException(runId);
        }
        List<RankedSlotView> ranked = slots.get();
        boolean weighted = ranked.stream().anyMatch(RankedSlotView::isWeighted);
        return new RetrievalInspectionResponse(runId, weighted, TIE_BREAK, ranked);
    }

    /**
     * Returns at most {@code limit} recent run ids, newest first.
     *
     * <p>A missing or non-positive limit falls back to
     * {@link #DEFAULT_HISTORY_LIMIT}; values above {@link #MAX_HISTORY_LIMIT}
     * are clamped so a caller cannot force an unbounded scan.
     */
    public List<String> history(Integer limit) {
        int effective = limit == null || limit <= 0 ? DEFAULT_HISTORY_LIMIT : limit;
        if (effective > MAX_HISTORY_LIMIT) {
            effective = MAX_HISTORY_LIMIT;
        }
        return repository.findRecentRunIds(effective);
    }
}
