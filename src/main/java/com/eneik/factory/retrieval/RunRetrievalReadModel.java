package com.eneik.factory.retrieval;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Read model for retrieval inspection.
 *
 * <p>Holds the ranked slots produced by the retrieval stage per run. The store is
 * append-only from the writer's point of view: a run's ranking is recorded once and
 * read many times, so reads are idempotent and side-effect free.
 */
@Component
public class RunRetrievalReadModel {

    /** Canonical tie-break rule, exposed verbatim to the operator UI. */
    public static final String TIE_BREAK_DESCRIPTION =
            "effectiveWeight desc, then tier rank (T3 > T2 > T1) desc, then entityCode asc";

    private static final Comparator<RetrievalSlotView> RANKING = Comparator
            .comparingDouble(RetrievalSlotView::getEffectiveWeight).reversed()
            .thenComparing(RetrievalSlotView::getTier, Comparator.reverseOrder())
            .thenComparing(RetrievalSlotView::getEntityCode);

    private final Map<String, List<RetrievalSlotView>> byRun = new LinkedHashMap<>();

    /** Records (or replaces) the ranking for a run. Slots are re-sorted canonically. */
    public synchronized void record(String runId, List<RetrievalSlotView> slots) {
        List<RetrievalSlotView> sorted = new ArrayList<>(slots);
        sorted.sort(RANKING);
        byRun.put(runId, List.copyOf(sorted));
    }

    /** Returns the ranked slots for a run, or empty when the run is unknown. */
    public synchronized Optional<RunRetrievalView> find(String runId) {
        List<RetrievalSlotView> slots = byRun.get(runId);
        if (slots == null) {
            return Optional.empty();
        }
        return Optional.of(new RunRetrievalView(runId, TIE_BREAK_DESCRIPTION, slots));
    }

    /** Known run ids, most recently recorded first. */
    public synchronized List<String> knownRunIds() {
        List<String> ids = new ArrayList<>(byRun.keySet());
        java.util.Collections.reverse(ids);
        return ids;
    }
}
