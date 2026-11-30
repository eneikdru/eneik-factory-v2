package com.eneik.factory.retrieval;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * In-memory implementation of {@link RetrievalInspectionRepository}.
 *
 * <p>Used as the default read model until a durable store is wired in. The
 * ordering rules (descending weight, ascending entity code on ties; newest run
 * first with ascending run id on ties) are enforced here so callers never
 * depend on insertion order.
 */
public final class InMemoryRetrievalInspectionRepository implements RetrievalInspectionRepository {

    private static final String TIE_BREAK =
            "descending effective weight, then ascending entity code";

    private final Map<String, RetrievalInspection> byRunId = new LinkedHashMap<>();
    private final Map<String, Long> runSequence = new LinkedHashMap<>();
    private long sequence;

    /** Registers a run's slots, applying the canonical ordering. */
    public synchronized void put(String runId, List<RetrievalSlot> slots) {
        Objects.requireNonNull(runId, "runId");
        List<RetrievalSlot> ordered = new ArrayList<>(Objects.requireNonNull(slots, "slots"));
        ordered.sort(Comparator
                .comparingDouble(RetrievalSlot::getWeight).reversed()
                .thenComparing(RetrievalSlot::getEntityCode));
        List<RetrievalSlot> ranked = new ArrayList<>(ordered.size());
        for (int i = 0; i < ordered.size(); i++) {
            RetrievalSlot s = ordered.get(i);
            ranked.add(new RetrievalSlot(s.getEntityCode(), s.getWeight(), s.getTier(), i + 1));
        }
        byRunId.put(runId, new RetrievalInspection(runId, ranked, TIE_BREAK));
        runSequence.put(runId, sequence++);
    }

    @Override
    public synchronized Optional<RetrievalInspection> findByRunId(String runId) {
        return Optional.ofNullable(byRunId.get(runId));
    }

    @Override
    public synchronized List<String> recentRunIds(int limit) {
        if (limit <= 0) {
            return List.of();
        }
        List<String> ids = new ArrayList<>(runSequence.keySet());
        ids.sort(Comparator
                .comparingLong((String id) -> runSequence.get(id)).reversed()
                .thenComparing(Comparator.naturalOrder()));
        return List.copyOf(ids.subList(0, Math.min(limit, ids.size())));
    }
}
