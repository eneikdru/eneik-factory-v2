package com.eneik.inspector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Deterministic in-memory implementation of {@link RetrievalInspectionStore}.
 *
 * <p>Used as the default bean until a persistent adapter is wired in a
 * follow-up slice. Ordering is fully deterministic: slots by descending
 * effective weight then ascending slot index; history by descending
 * createdAt then descending runId.
 */
public class InMemoryRetrievalInspectionStore implements RetrievalInspectionStore {

    private static final Comparator<RetrievalSlotView> SLOT_ORDER =
            Comparator.comparingDouble(RetrievalSlotView::getEffectiveWeight)
                    .reversed()
                    .thenComparingInt(RetrievalSlotView::getSlotIndex);

    private static final Comparator<RetrievalRunView> RUN_ORDER =
            Comparator.comparing(RetrievalRunView::getCreatedAt)
                    .reversed()
                    .thenComparing(RetrievalRunView::getRunId, Comparator.reverseOrder());

    private final Map<String, RetrievalRunView> runs = new LinkedHashMap<>();

    public synchronized void put(RetrievalRunView run) {
        List<RetrievalSlotView> ordered = new ArrayList<>(run.getSlots());
        ordered.sort(SLOT_ORDER);
        runs.put(run.getRunId(), new RetrievalRunView(
                run.getRunId(), run.getCreatedAt(), run.getTieBreakDescription(), ordered));
    }

    @Override
    public synchronized Optional<RetrievalRunView> findRun(String runId) {
        return Optional.ofNullable(runs.get(runId));
    }

    @Override
    public synchronized List<RetrievalRunView> findRecentRuns(int limit) {
        List<RetrievalRunView> all = new ArrayList<>(runs.values());
        all.sort(RUN_ORDER);
        if (all.size() <= limit) {
            return List.copyOf(all);
        }
        return List.copyOf(all.subList(0, limit));
    }
}
