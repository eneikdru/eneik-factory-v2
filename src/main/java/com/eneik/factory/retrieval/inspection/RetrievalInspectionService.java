package com.eneik.factory.retrieval.inspection;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Read model for retrieval inspection.
 *
 * <p>Ranking rule (fixed, deterministic):
 * <ol>
 *   <li>descending effective weight;</li>
 *   <li>ascending entity code;</li>
 *   <li>ascending slot code.</li>
 * </ol>
 * The rule is stated once here and reported verbatim through
 * {@link #TIE_BREAK_DESCRIPTION} so the UI never re-derives it.
 */
public class RetrievalInspectionService {

    public static final String TIE_BREAK_DESCRIPTION =
            "Ordered by effective weight descending; ties broken by entity code ascending, then slot code ascending.";

    private static final Comparator<RankedSlotView> RANKING = Comparator
            .comparingDouble(RankedSlotView::getEffectiveWeight).reversed()
            .thenComparing(RankedSlotView::getEntityCode)
            .thenComparing(RankedSlotView::getSlotCode);

    private final Map<String, List<RankedSlotView>> slotsByRun = new LinkedHashMap<>();
    private final Map<String, String> statusByRun = new LinkedHashMap<>();
    private long sequenceCounter;

    /** Records the raw (unranked) slots for a run; ranking is applied on read. */
    public synchronized void recordRun(String runId, String status, List<RankedSlotView> unrankedSlots) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(unrankedSlots, "unrankedSlots");
        List<RankedSlotView> ranked = new ArrayList<>(unrankedSlots);
        ranked.sort(RANKING);
        List<RankedSlotView> renumbered = new ArrayList<>(ranked.size());
        for (int i = 0; i < ranked.size(); i++) {
            RankedSlotView slot = ranked.get(i);
            renumbered.add(new RankedSlotView(i + 1, slot.getEntityCode(), slot.getSlotCode(),
                    slot.getEffectiveWeight(), slot.getTier()));
        }
        slotsByRun.put(runId, List.copyOf(renumbered));
        statusByRun.put(runId, status);
        sequenceCounter++;
    }

    public synchronized RetrievalInspectionView inspect(String runId) {
        List<RankedSlotView> slots = slotsByRun.get(runId);
        if (slots == null) {
            throw new UnknownRunException(runId);
        }
        return new RetrievalInspectionView(runId, TIE_BREAK_DESCRIPTION, slots);
    }

    /**
     * Returns at most {@code limit} runs, newest first (stable: equal sequence
     * values fall back to run id ascending).
     */
    public synchronized List<RunSummaryView> history(int limit) {
        if (limit < 0) {
            throw new IllegalArgumentException("limit must be >= 0");
        }
        List<RunSummaryView> all = new ArrayList<>();
        long seq = sequenceCounter;
        for (Map.Entry<String, String> entry : statusByRun.entrySet()) {
            all.add(new RunSummaryView(entry.getKey(), entry.getValue(), seq--));
        }
        all.sort(Comparator.comparingLong(RunSummaryView::getSequence).reversed()
                .thenComparing(RunSummaryView::getRunId));
        if (all.size() <= limit) {
            return List.copyOf(all);
        }
        return List.copyOf(all.subList(0, limit));
    }
}
