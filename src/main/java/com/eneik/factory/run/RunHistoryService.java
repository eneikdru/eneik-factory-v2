package com.eneik.factory.run;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Single authoritative writer for run and stage-transition history.
 *
 * <p>Every mutation is a conditional UPDATE guarded on the run's current
 * status, so a concurrent writer cannot lose an update or resurrect a
 * finished run. The transition row and the run's last-completed-stage are
 * written inside one transaction, giving a single atomic write per stage.
 */
@Service
public class RunHistoryService {

    private final RunRepository runs;
    private final StageTransitionRepository transitions;
    private final Clock clock;

    public RunHistoryService(RunRepository runs,
                             StageTransitionRepository transitions,
                             Clock clock) {
        this.runs = runs;
        this.transitions = transitions;
        this.clock = clock;
    }

    /** Creates a new RUNNING run. */
    @Transactional
    public Run startRun(UUID runId) {
        Instant now = clock.instant();
        return runs.save(new Run(runId, now));
    }

    /**
     * Records a completed stage atomically: the transition row and the run's
     * last-completed-stage are written in one transaction. Returns true when
     * the write landed, false when the run was no longer RUNNING.
     */
    @Transactional
    public boolean recordStage(UUID runId, String stage, StageOutcome outcome,
                               Duration duration) {
        Instant now = clock.instant();
        int updated = runs.recordStageCompletion(runId, stage, now);
        if (updated == 0) {
            return false;
        }
        transitions.save(new StageTransition(UUID.randomUUID(), runId, stage, outcome,
                duration.toMillis(), now));
        return true;
    }

    /** Refreshes the heartbeat of a still-running run. */
    @Transactional
    public boolean heartbeat(UUID runId) {
        return runs.recordHeartbeat(runId, clock.instant()) > 0;
    }

    /**
     * Marks every run whose heartbeat is older than the timeout as STALLED.
     * Each transition is a guarded UPDATE, so a run that just completed is
     * never overwritten by the stall detector.
     */
    @Transactional
    public int detectStalls(Duration timeout) {
        Instant cutoff = clock.instant().minus(timeout);
        List<Run> stalled = runs.findStalled(cutoff);
        int marked = 0;
        for (Run run : stalled) {
            marked += runs.transitionStatus(run.getId(), RunStatus.RUNNING,
                    RunStatus.STALLED, "stall: no heartbeat within " + timeout);
        }
        return marked;
    }

    /** Returns the ordered transition history for a run. */
    @Transactional(readOnly = true)
    public List<StageTransition> history(UUID runId) {
        return transitions.findByRunIdOrderByRecordedAtAsc(runId);
    }
}
