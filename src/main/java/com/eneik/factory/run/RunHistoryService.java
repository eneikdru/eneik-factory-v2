package com.eneik.factory.run;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Single write path for run and stage-transition history.
 *
 * <p>Every state change is an atomically guarded database update; nothing here
 * reads a status and then saves the entity back, which would leave a window for
 * a concurrent writer to resurrect finished work.</p>
 */
@Service
public class RunHistoryService {

    private final RunRepository runs;
    private final StageTransitionRepository transitions;
    private final Clock clock;

    public RunHistoryService(RunRepository runs, StageTransitionRepository transitions, Clock clock) {
        this.runs = runs;
        this.transitions = transitions;
        this.clock = clock;
    }

    @Transactional
    public Run startRun(String runId) {
        Instant now = clock.instant();
        return runs.save(new Run(runId, now));
    }

    /**
     * Record a completed stage and advance the run in one transaction.
     *
     * @throws IllegalStateException when the run is no longer RUNNING
     */
    @Transactional
    public StageTransition recordStage(String runId, String stage, StageOutcome outcome, long durationMs) {
        Instant now = clock.instant();
        int advanced = runs.advanceStage(runId, stage, now);
        if (advanced == 0) {
            throw new IllegalStateException("run " + runId + " is not RUNNING; refusing to record stage " + stage);
        }
        return transitions.save(new StageTransition(runId, stage, outcome, durationMs, now));
    }

    @Transactional
    public boolean completeRun(String runId) {
        return runs.complete(runId, clock.instant()) == 1;
    }

    @Transactional
    public boolean failRun(String runId, String reason) {
        return runs.fail(runId, reason, clock.instant()) == 1;
    }

    @Transactional(readOnly = true)
    public List<StageTransition> history(String runId) {
        return transitions.findByRunIdOrderByRecordedAtAscIdAsc(runId);
    }

    /**
     * The stage a crashed run must resume from: the last stage recorded as
     * SUCCEEDED, or empty when nothing has completed yet.
     */
    @Transactional(readOnly = true)
    public Optional<String> lastSuccessfulStage(String runId) {
        List<StageTransition> all = transitions.findByRunIdOrderByRecordedAtAscIdAsc(runId);
        String last = null;
        for (StageTransition t : all) {
            if (t.getOutcome() == StageOutcome.SUCCEEDED) {
                last = t.getStage();
            }
        }
        return Optional.ofNullable(last);
    }

    @Transactional(readOnly = true)
    public boolean isStageCompleted(String runId, String stage) {
        return transitions.existsByRunIdAndStage(runId, stage);
    }

    /**
     * Mark every RUNNING run whose heartbeat is older than the timeout as
     * FAILED with a stall reason. Each write is individually guarded, so a run
     * that completed concurrently is left untouched.
     *
     * @return ids of the runs actually marked failed
     */
    @Transactional
    public List<String> detectStalled(Duration timeout) {
        Instant now = clock.instant();
        Instant cutoff = now.minus(timeout);
        List<Run> stalled = runs.findStalled(cutoff);
        return stalled.stream()
                .filter(r -> runs.fail(r.getId(), "stalled: no heartbeat for " + timeout.toMillis() + "ms", now) == 1)
                .map(Run::getId)
                .toList();
    }
}
