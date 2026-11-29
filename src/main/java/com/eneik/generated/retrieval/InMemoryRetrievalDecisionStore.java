package com.eneik.generated.retrieval;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Runnable implementation of the retrieval audit trail for the current no-datastore runtime.
 *
 * <p>Each run is stored as a single immutable record, which is exactly the shape the SQL schema
 * uses: selections and failed-slot rows live inside the run, so removing a run at retention time
 * removes them too and can never leave an orphan (the DDL expresses the same rule as
 * {@code ON DELETE CASCADE}).
 *
 * <p>Both mutating operations are atomically guarded against concurrent writers:
 * {@link #save(RetrievalRunRecord)} uses a per-key compute (compare-and-swap), and
 * {@link #purgeOlderThan(Instant)} uses a conditional remove, so a concurrent save can never be
 * silently dropped and a duplicate write can never resurrect purged work.
 */
public final class InMemoryRetrievalDecisionStore implements RetrievalDecisionStore {

    private final ConcurrentMap<String, RetrievalRunRecord> runs = new ConcurrentHashMap<>();

    @Override
    public void save(RetrievalRunRecord record) {
        Objects.requireNonNull(record, "record");
        runs.compute(record.runId(), (runId, existing) -> {
            if (existing == null) {
                return record;
            }
            if (existing.equals(record)) {
                return existing;
            }
            throw new IllegalStateException(
                    "retrieval run " + runId + " is already recorded with different content; audit records are append-only");
        });
    }

    @Override
    public Optional<RetrievalRunRecord> findByRunId(String runId) {
        Objects.requireNonNull(runId, "runId");
        return Optional.ofNullable(runs.get(runId));
    }

    @Override
    public List<RetrievalSelection> findSelectionsByRunId(String runId) {
        Objects.requireNonNull(runId, "runId");
        RetrievalRunRecord record = runs.get(runId);
        return record == null ? List.of() : record.selections();
    }

    @Override
    public int purgeOlderThan(Instant cutoff) {
        Objects.requireNonNull(cutoff, "cutoff");
        int purged = 0;
        for (String runId : runs.keySet()) {
            RetrievalRunRecord candidate = runs.get(runId);
            if (candidate != null
                    && candidate.createdAt().isBefore(cutoff)
                    && runs.remove(runId, candidate)) {
                purged++;
            }
        }
        return purged;
    }
}
