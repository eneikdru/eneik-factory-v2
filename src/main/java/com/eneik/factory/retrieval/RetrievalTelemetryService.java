package com.eneik.factory.retrieval;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RetrievalTelemetryService {

    private final RetrievalRunRepository runRepository;
    private final RetrievalSelectionRepository selectionRepository;
    private final Clock clock;

    public RetrievalTelemetryService(RetrievalRunRepository runRepository,
                                     RetrievalSelectionRepository selectionRepository,
                                     Clock clock) {
        this.runRepository = runRepository;
        this.selectionRepository = selectionRepository;
        this.clock = clock;
    }

    @Transactional
    public RetrievalRun recordRun(String runId, String queryText, List<SelectionRecord> selections, String failedSlotId) {
        Instant now = Instant.now(clock).truncatedTo(ChronoUnit.MILLIS);
        RetrievalRun run = new RetrievalRun(runId, queryText, now);
        if (failedSlotId != null) {
            run.markDegraded("slot load failed: " + failedSlotId);
        }
        runRepository.save(run);

        for (SelectionRecord record : selections) {
            selectionRepository.save(new RetrievalSelection(
                    runId, record.slotId(), record.effectiveWeight(), record.tieBreak(), false));
        }
        if (failedSlotId != null) {
            selectionRepository.save(new RetrievalSelection(runId, failedSlotId, 0.0d, "NONE", true));
        }
        return run;
    }

    @Transactional(readOnly = true)
    public List<RetrievalSelection> selectionsForRun(String runId) {
        return selectionRepository.findByRunIdOrderByEffectiveWeightDesc(runId);
    }

    @Transactional
    public int purgeOlderThan(Instant cutoff) {
        selectionRepository.deleteAll(selectionRepository.findAll().stream()
                .filter(s -> runRepository.findById(s.getRunId())
                        .map(r -> r.getCreatedAt().isBefore(cutoff))
                        .orElse(false))
                .toList());
        return runRepository.deleteRunsOlderThan(cutoff);
    }

    public record SelectionRecord(String slotId, double effectiveWeight, String tieBreak) {
    }
}
