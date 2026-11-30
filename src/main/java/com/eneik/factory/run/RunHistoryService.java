package com.eneik.factory.run;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records run and stage-transition history in single atomic writes and answers
 * the resume / stall-detection questions from that one authoritative history.
 *
 * <p>All lifecycle mutations go through the repository's conditional UPDATEs;
 * this service never performs a read-then-save on a status field.</p>
 */
@Service
public class RunHistoryService {

    private final RunRepository runRepository;
    private final StageTransitionRepository transitionRepository;
    private final Clock clock;

    public RunHistoryService(RunRepository runRepository,
                             StageTransitionRepository transitionRepository,
                             Clock clock) {
        this.runRepository = runRepository;
        this.transitionRepository = transitionRepository;
        this.clock = clock;
    }

    /** Creates a new PENDING run. */
    @Transactional
    public RunEntity startRun(UUID runId) {
        Instant now = clock.instant();
        return runRepository.save(new RunEntity(runId, now));
    }

    /** Atomically moves a PENDING run to RUNNING. */
    @Transactional
    public boolean beginRun(UUID runId) {
        Instant now = clock.instant();
        return runRepository.compareAndSwapStatus(
                runId, RunStatus.PENDING, RunStatus.RUNNING, null, now) == 1;
    }

    /**
     * Records a completed stage and its transition in one atomic write.
     *
     * @return {@code true} when the transition was persisted; {@code false} when
     *         the run is no longer RUNNING (a concurrent writer finished it).
     */
    @Transactional
    public boolean recordStageCompletion(UUID runId, String stage, StageOutcome outcome,
                                         Duration duration) {
        Instant now = clock.instant();
        int updated = runRepository.recordSuccessfulStage(runId, stage, now);
        if (updated != 1) {
            return false;
        }
        int nextSequence = transitionRepository.findMaxSequenceNumber(runId) + 1;
        transitionRepository.save(new StageTransitionEntity(
                runId, stage, outcome, duration.toMillis(), nextSequence, now));
        return true;
    }

    /** Refreshes the heartbeat of a running run. */
    @Transactional
    public boolean heartbeat(UUID runId) {
        return runRepository.touchHeartbeat(runId, clock.instant()) == 1;
    }

    /**
     * The stage a crashed run must resume from: the last recorded successful
     * stage, or empty when no stage has succeeded yet.
     */
    @Transactional(readOnly = true)
    public Optional<String> resumeStage(UUID runId) {
        return transitionRepository.findLastSucceeded(runId).map(StageTransitionEntity::getStage);
    }

    /**
     * Marks every RUNNING run whose heartbeat is older than its stall timeout as
     * STALLED with a stall reason. Returns the ids actually transitioned.
     */
    @Transactional
    public List<UUID> detectStalls() {
        Instant now = clock.instant();
        List<RunEntity> candidates = runRepository.findStalledCandidates(now.minus(Duration.ofSeconds(0)));
        return candidates.stream()
                .filter(run -> {
                    Instant heartbeat = run.getHeartbeatAt();
                    Instant cutoff = now.minus(Duration.ofSeconds(run.getStallTimeoutSeconds()));
                    return heartbeat == null || heartbeat.isBefore(cutoff);
                })
                .filter(run -> runRepository.markStalled(
                        run.getId(),
                        now.minus(Duration.ofSeconds(run.getStallTimeoutSeconds())),
                        "stall: no heartbeat within " + run.getStallTimeoutSeconds() + "s",
                        now) == 1)
                .map(RunEntity::getId)
                .toList();
    }
}
