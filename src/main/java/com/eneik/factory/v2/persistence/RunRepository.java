package com.eneik.factory.v2.persistence;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Persistence gateway for runs and their stage transitions.
 *
 * <p>All state-changing operations are expressed as guarded database updates
 * or as inserts protected by a unique constraint, never as a plain
 * read-then-save, so a concurrent writer cannot silently resurrect a run that
 * already reached a terminal state.</p>
 */
public class RunRepository {

    private final EntityManager entityManager;

    public RunRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public RunEntity create(String runId, Instant now) {
        RunEntity run = new RunEntity(runId, "RUNNING", now);
        entityManager.persist(run);
        return run;
    }

    public Optional<RunEntity> find(String runId) {
        return Optional.ofNullable(entityManager.find(RunEntity.class, runId));
    }

    public Optional<RunEntity> findForUpdate(String runId) {
        return Optional.ofNullable(
                entityManager.find(RunEntity.class, runId, LockModeType.PESSIMISTIC_WRITE));
    }

    /**
     * Atomically records a stage transition and advances the run's current
     * stage in the same transaction. The unique constraint on
     * (run_id, stage, attempt) rejects a repeated write of an already-recorded
     * stage, so a completed stage is never recorded twice.
     */
    public RunStageTransitionEntity recordTransition(String runId, String stage, int attempt,
                                                     String outcome, long durationMs,
                                                     Instant now) {
        RunStageTransitionEntity transition =
                new RunStageTransitionEntity(runId, stage, attempt, outcome, durationMs, now);
        entityManager.persist(transition);

        RunEntity run = entityManager.find(RunEntity.class, runId, LockModeType.PESSIMISTIC_WRITE);
        if (run == null) {
            throw new IllegalStateException("Unknown run: " + runId);
        }
        run.setCurrentStage(stage);
        run.setLastHeartbeat(now);
        run.setUpdatedAt(now);
        return transition;
    }

    /**
     * Guarded terminal transition: only a run still in RUNNING can be marked
     * failed. Returns the number of rows actually changed (0 or 1).
     */
    public int markFailedIfRunning(String runId, String reason, Instant now) {
        return entityManager.createQuery(
                        "UPDATE RunEntity r SET r.status = :failed, r.failureReason = :reason, "
                                + "r.updatedAt = :now WHERE r.id = :id AND r.status = :running")
                .setParameter("failed", "FAILED")
                .setParameter("reason", reason)
                .setParameter("now", now)
                .setParameter("id", runId)
                .setParameter("running", "RUNNING")
                .executeUpdate();
    }

    public List<RunStageTransitionEntity> transitionsOf(String runId) {
        return entityManager.createQuery(
                        "SELECT t FROM RunStageTransitionEntity t WHERE t.runId = :id "
                                + "ORDER BY t.recordedAt ASC, t.id ASC",
                        RunStageTransitionEntity.class)
                .setParameter("id", runId)
                .getResultList();
    }

    /**
     * Returns the last successfully recorded stage of a run, which is the
     * resume point after a crash.
     */
    public Optional<String> lastSuccessfulStage(String runId) {
        List<String> stages = entityManager.createQuery(
                        "SELECT t.stage FROM RunStageTransitionEntity t "
                                + "WHERE t.runId = :id AND t.outcome = :ok "
                                + "ORDER BY t.recordedAt DESC, t.id DESC",
                        String.class)
                .setParameter("id", runId)
                .setParameter("ok", "SUCCEEDED")
                .setMaxResults(1)
                .getResultList();
        return stages.stream().findFirst();
    }

    /**
     * Stall detection: runs still RUNNING whose last heartbeat is older than
     * the given cutoff.
     */
    public List<RunEntity> findStalled(Instant cutoff) {
        return entityManager.createQuery(
                        "SELECT r FROM RunEntity r WHERE r.status = :running "
                                + "AND r.lastHeartbeat < :cutoff",
                        RunEntity.class)
                .setParameter("running", "RUNNING")
                .setParameter("cutoff", cutoff)
                .getResultList();
    }
}
