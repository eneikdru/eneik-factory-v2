package com.eneik.factory.retrieval.inspection;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Application service for retrieval inspection.
 *
 * <p>All ordering is delegated to the repository, which guarantees a deterministic
 * ranking; this service only validates inputs, enforces the history limit and attaches
 * the tie-break description.</p>
 */
public class RetrievalInspectionService {

    /** Rigid designator for the ranking rule, shared with the UI and the contract docs. */
    public static final String TIE_BREAK_DESCRIPTION =
            "effectiveWeight DESC, then entityCode ASC, then slotCode ASC";

    public static final int DEFAULT_HISTORY_LIMIT = 20;
    public static final int MAX_HISTORY_LIMIT = 200;

    private final RunInspectionRepository repository;

    public RetrievalInspectionService(RunInspectionRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    public RunInspectionResponse inspectRun(String runId) {
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("runId must not be blank");
        }
        Optional<List<RankedSlotView>> slots = repository.findRankedSlots(runId);
        if (slots.isEmpty()) {
            throw new RunNotFoundException(runId);
        }
        return new RunInspectionResponse(runId, TIE_BREAK_DESCRIPTION, slots.get());
    }

    public List<String> recentRuns(Integer limit) {
        int effectiveLimit = normalizeLimit(limit);
        List<String> runIds = repository.findRecentRunIds(effectiveLimit);
        if (runIds.size() <= effectiveLimit) {
            return runIds;
        }
        return new ArrayList<>(runIds.subList(0, effectiveLimit));
    }

    private static int normalizeLimit(Integer limit) {
        if (limit == null) {
            return DEFAULT_HISTORY_LIMIT;
        }
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be >= 1");
        }
        return Math.min(limit, MAX_HISTORY_LIMIT);
    }
}
