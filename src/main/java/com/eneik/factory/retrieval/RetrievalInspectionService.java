package com.eneik.factory.retrieval;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Read-only service backing the retrieval inspection endpoint.
 *
 * <p>Ranking order is fixed and total: effective weight descending, then the
 * tie-break ordinal ascending. Because the order is total, repeated identical
 * queries return identical results (idempotent read).</p>
 */
public class RetrievalInspectionService {

    /** Stable, human-readable description of the ranking tie-break rule. */
    public static final String TIE_BREAK_DESCRIPTION =
            "effective_weight DESC, then tie_break_ordinal ASC";

    /** Upper bound applied to history queries so a caller cannot request unbounded data. */
    public static final int MAX_HISTORY_LIMIT = 100;

    private static final Comparator<RankedSlotView> RANKING_ORDER =
            Comparator.comparing(RankedSlotView::getEffectiveWeight, Comparator.reverseOrder())
                    .thenComparingInt(RankedSlotView::getTieBreakOrdinal)
                    .thenComparingInt(RankedSlotView::getSlotIndex);

    private final Map<String, List<RankedSlotView>> slotsByRun = new ConcurrentHashMap<>();
    private final List<String> runHistory = Collections.synchronizedList(new ArrayList<>());

    /**
     * Registers the ranked slots of a run. Intended for the ingestion side of the
     * slice; the inspection endpoint only reads.
     */
    public void registerRun(String runId, List<RankedSlotView> slots) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(slots, "slots");
        List<RankedSlotView> ordered = new ArrayList<>(slots);
        ordered.sort(RANKING_ORDER);
        slotsByRun.put(runId, Collections.unmodifiableList(ordered));
        synchronized (runHistory) {
            if (!runHistory.contains(runId)) {
                runHistory.add(runId);
            }
        }
    }

    /**
     * Returns the ranked slots of a run.
     *
     * @throws RetrievalRunNotFoundException when the run is unknown
     */
    public List<RankedSlotView> rankedSlots(String runId) {
        Objects.requireNonNull(runId, "runId");
        List<RankedSlotView> slots = slotsByRun.get(runId);
        if (slots == null) {
            throw new RetrievalRunNotFoundException(runId);
        }
        return slots;
    }

    /**
     * Returns at most {@code limit} run identifiers, most recently registered first.
     * The sort is stable: registration order is preserved for equal timestamps.
     */
    public List<String> history(int limit) {
        int bounded = Math.max(0, Math.min(limit, MAX_HISTORY_LIMIT));
        List<String> snapshot;
        synchronized (runHistory) {
            snapshot = new ArrayList<>(runHistory);
        }
        Collections.reverse(snapshot);
        if (snapshot.size() <= bounded) {
            return Collections.unmodifiableList(snapshot);
        }
        return Collections.unmodifiableList(new ArrayList<>(snapshot.subList(0, bounded)));
    }

    /**
     * Returns the effective weight of a slot, or empty when the run or slot is unknown.
     */
    public Optional<BigDecimal> effectiveWeight(String runId, int slotIndex) {
        List<RankedSlotView> slots = slotsByRun.get(runId);
        if (slots == null) {
            return Optional.empty();
        }
        for (RankedSlotView slot : slots) {
            if (slot.getSlotIndex() == slotIndex) {
                return Optional.of(slot.getEffectiveWeight());
            }
        }
        return Optional.empty();
    }

    /**
     * Builds the response payload for a run inspection request.
     */
    public Map<String, Object> inspect(String runId) {
        List<RankedSlotView> slots = rankedSlots(runId);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("runId", runId);
        payload.put("tieBreak", TIE_BREAK_DESCRIPTION);
        payload.put("slots", slots);
        return payload;
    }
}
