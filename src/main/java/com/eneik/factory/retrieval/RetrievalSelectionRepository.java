package com.eneik.factory.retrieval;

import com.eneik.inspector.RankedSlotView;
import com.eneik.inspector.RetrievalRunSummary;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Read-only access to persisted retrieval selections.
 *
 * <p>This is a read model only: no method mutates state, so no read-then-save race can occur.
 * Implementations must return slots already ordered by rank ascending.</p>
 */
public interface RetrievalSelectionRepository {

    /**
     * @return the ranked slots for the run, or empty when the run id is unknown.
     */
    Optional<List<RankedSlotView>> findRankedSlots(String runId);

    /**
     * @param limit maximum number of runs to return, already clamped by the caller.
     * @return runs ordered by createdAt descending, then runId descending (stable).
     */
    List<RetrievalRunSummary> findRecentRuns(int limit);

    /**
     * In-memory implementation used by the API slice and its tests.
     */
    final class InMemory implements RetrievalSelectionRepository {

        private final List<RunRecord> runs = new ArrayList<>();

        public void addRun(String runId, Instant createdAt, List<RankedSlotView> slots) {
            runs.add(new RunRecord(runId, createdAt, new ArrayList<>(slots)));
        }

        @Override
        public Optional<List<RankedSlotView>> findRankedSlots(String runId) {
            for (RunRecord record : runs) {
                if (record.runId.equals(runId)) {
                    List<RankedSlotView> ordered = new ArrayList<>(record.slots);
                    ordered.sort((a, b) -> Integer.compare(a.getRank(), b.getRank()));
                    return Optional.of(ordered);
                }
            }
            return Optional.empty();
        }

        @Override
        public List<RetrievalRunSummary> findRecentRuns(int limit) {
            List<RunRecord> ordered = new ArrayList<>(runs);
            ordered.sort((a, b) -> {
                int byTime = b.createdAt.compareTo(a.createdAt);
                if (byTime != 0) {
                    return byTime;
                }
                return b.runId.compareTo(a.runId);
            });
            List<RetrievalRunSummary> result = new ArrayList<>();
            for (RunRecord record : ordered) {
                if (result.size() >= limit) {
                    break;
                }
                result.add(new RetrievalRunSummary(record.runId, record.createdAt, record.slots.size()));
            }
            return result;
        }

        private static final class RunRecord {
            private final String runId;
            private final Instant createdAt;
            private final List<RankedSlotView> slots;

            private RunRecord(String runId, Instant createdAt, List<RankedSlotView> slots) {
                this.runId = runId;
                this.createdAt = createdAt;
                this.slots = slots;
            }
        }
    }

    /**
     * Convenience factory for a slot view with a fixed scale so JSON output is stable.
     */
    static RankedSlotView slot(int rank, String entityCode, String slotCode,
                               String effectiveWeight, String baseWeight, String tier) {
        return new RankedSlotView(rank, entityCode, slotCode,
                new BigDecimal(effectiveWeight), new BigDecimal(baseWeight), tier);
    }
}
