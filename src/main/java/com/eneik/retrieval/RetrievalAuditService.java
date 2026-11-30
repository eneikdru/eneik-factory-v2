package com.eneik.retrieval;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Records retrieval decisions for audit and calibration.
 *
 * <p>The {@link Clock} is injected so tests can pin time and stay
 * reproducible; no call site reads the wall clock directly.</p>
 */
@Service
public class RetrievalAuditService {

    private final RetrievalRunRepository repository;
    private final Clock clock;

    public RetrievalAuditService(RetrievalRunRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /**
     * Persists a completed run. If {@code failedSlotId} is non-null the run is
     * recorded as DEGRADED with that slot id, never as FAILED.
     */
    @Transactional
    public RetrievalRun recordRun(UUID runId,
                                  String queryText,
                                  List<RetrievalSelection> selections,
                                  String failedSlotId) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        RetrievalRun run = new RetrievalRun(runId, queryText, now);
        for (RetrievalSelection selection : selections) {
            run.addSelection(selection);
        }
        if (failedSlotId != null) {
            run.markDegraded(failedSlotId);
        }
        return repository.save(run);
    }

    @Transactional(readOnly = true)
    public List<RetrievalSelection> selectionsForRun(UUID runId) {
        return repository.findSelectionsByRunIdOrderByWeight(runId);
    }

    /**
     * Deletes runs older than {@code retentionDays}. Returns the number of runs
     * purged; their selections go with them via the cascade.
     */
    @Transactional
    public int purgeExpired(int retentionDays) {
        Instant cutoff = clock.instant().minus(retentionDays, ChronoUnit.DAYS);
        return repository.purgeOlderThan(cutoff);
    }
}
