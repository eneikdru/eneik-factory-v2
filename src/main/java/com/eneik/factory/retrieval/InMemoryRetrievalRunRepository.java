package com.eneik.factory.retrieval;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * In-memory repository used by this slice. It is deliberately small: the
 * persistence layer is a separate slice and this class only has to honour the
 * ordering contract declared on {@link RetrievalRunRepository}.
 */
public final class InMemoryRetrievalRunRepository implements RetrievalRunRepository {

    private static final Comparator<RetrievalRun> HISTORY_ORDER =
            Comparator.comparing(RetrievalRun::getRankedAt).reversed()
                    .thenComparing(RetrievalRun::getRunId);

    private final Map<String, RetrievalRun> runs = new LinkedHashMap<>();

    public void save(RetrievalRun run) {
        runs.put(run.getRunId(), run);
    }

    @Override
    public Optional<RetrievalRun> findById(String runId) {
        return Optional.ofNullable(runs.get(runId));
    }

    @Override
    public List<RetrievalRun> findHistory(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be > 0");
        }
        List<RetrievalRun> ordered = new ArrayList<>(runs.values());
        ordered.sort(HISTORY_ORDER);
        if (ordered.size() <= limit) {
            return List.copyOf(ordered);
        }
        return List.copyOf(ordered.subList(0, limit));
    }
}
