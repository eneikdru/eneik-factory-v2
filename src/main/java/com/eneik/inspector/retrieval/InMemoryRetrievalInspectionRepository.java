package com.eneik.inspector.retrieval;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Repository;

/**
 * In-memory read model for retrieval inspection.
 *
 * <p>This is the smallest safe implementation for the slice: it holds no
 * persistence concerns and can be replaced by a database-backed repository
 * without changing the API contract. History is sorted by runId ascending so
 * the ordering is deterministic and reproducible in tests.</p>
 */
@Repository
public class InMemoryRetrievalInspectionRepository implements RetrievalInspectionRepository {

    private static final Comparator<RetrievalRunView> BY_RUN_ID =
            Comparator.comparing(RetrievalRunView::getRunId);

    private final Map<String, RetrievalRunView> runs = new LinkedHashMap<>();

    @Override
    public Optional<RetrievalRunView> findByRunId(String runId) {
        return Optional.ofNullable(runs.get(runId));
    }

    @Override
    public List<RetrievalRunView> findHistory(int limit) {
        List<RetrievalRunView> ordered = new ArrayList<>(runs.values());
        ordered.sort(BY_RUN_ID);
        if (ordered.size() <= limit) {
            return List.copyOf(ordered);
        }
        return List.copyOf(ordered.subList(0, limit));
    }

    /**
     * Registers a run result. Intended for wiring and tests only.
     */
    public void put(RetrievalRunView run) {
        runs.put(run.getRunId(), run);
    }
}
