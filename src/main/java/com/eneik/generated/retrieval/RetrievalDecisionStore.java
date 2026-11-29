package com.eneik.generated.retrieval;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Storage contract for the retrieval audit trail. Deliberately persistence-agnostic: this module
 * ships no driver or migration runtime because the datastore is an architecture decision this role
 * does not own (ACP-104). {@code db/migration/V20261129223429786__retrieval_decision_audit.sql}
 * is the schema of record that any future implementation must match.
 */
public interface RetrievalDecisionStore {

    /**
     * Records a completed run. Append-only in effect: re-saving byte-identical content is a no-op,
     * re-saving different content for an already recorded run id is rejected rather than silently
     * overwriting audit history.
     *
     * @throws IllegalStateException when the run id is already recorded with different content
     */
    void save(RetrievalRunRecord record);

    /** The full run record, including tie-break, failure evidence and canonical selection order. */
    Optional<RetrievalRunRecord> findByRunId(String runId);

    /** All selections for one run in descending effective-weight order; empty for an unknown run. */
    List<RetrievalSelection> findSelectionsByRunId(String runId);

    /**
     * Removes every run created strictly before {@code cutoff}, together with all selections and
     * failed-slot rows that belong to it. Runs at or after the cutoff keep their selections intact.
     *
     * @return the number of runs removed
     */
    int purgeOlderThan(Instant cutoff);

    /**
     * Retention entry point: purges runs older than {@code retentionWindow} relative to the supplied
     * clock. The clock is a parameter so that expiry behaviour is deterministic under test.
     */
    default int purgeExpired(Clock clock, Duration retentionWindow) {
        Objects.requireNonNull(clock, "clock");
        Objects.requireNonNull(retentionWindow, "retentionWindow");
        if (retentionWindow.isNegative()) {
            throw new IllegalArgumentException("retentionWindow must not be negative but was " + retentionWindow);
        }
        return purgeOlderThan(clock.instant().minus(retentionWindow));
    }
}
