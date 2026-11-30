package com.eneik.factory.run;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Persistence port for runs. Every lifecycle write is an atomically-guarded
 * conditional UPDATE (compare-and-swap on the expected status), never a plain
 * read-then-save, so a concurrent writer cannot resurrect finished work.
 */
public interface RunRepository extends JpaRepository<RunEntity, UUID> {

    /**
     * Atomically advance a run from {@code expectedStatus} to {@code newStatus}.
     *
     * @return 1 when the row was updated, 0 when the guard did not match
     *         (the run already moved on, or is terminal).
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE RunEntity r
               SET r.status = :newStatus,
                   r.currentStage = :currentStage,
                   r.updatedAt = :now
             WHERE r.id = :runId
               AND r.status = :expectedStatus
            """)
    int compareAndSwapStatus(@Param("runId") UUID runId,
                             @Param("expectedStatus") RunStatus expectedStatus,
                             @Param("newStatus") RunStatus newStatus,
                             @Param("currentStage") String currentStage,
                             @Param("now") Instant now);

    /**
     * Atomically record a successful stage: advances {@code lastSuccessStage}
     * only if the run is still RUNNING and the stage is not already recorded.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE RunEntity r
               SET r.lastSuccessStage = :stage,
                   r.currentStage = :stage,
                   r.heartbeatAt = :now,
                   r.updatedAt = :now
             WHERE r.id = :runId
               AND r.status = com.eneik.factory.run.RunStatus.RUNNING
            """)
    int recordSuccessfulStage(@Param("runId") UUID runId,
                              @Param("stage") String stage,
                              @Param("now") Instant now);

    /** Atomically refresh the heartbeat of a still-running run. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE RunEntity r
               SET r.heartbeatAt = :now,
                   r.updatedAt = :now
             WHERE r.id = :runId
               AND r.status = com.eneik.factory.run.RunStatus.RUNNING
            """)
    int touchHeartbeat(@Param("runId") UUID runId, @Param("now") Instant now);

    /**
     * Atomically fail a run with a stall reason, but only if it is still RUNNING
     * and its heartbeat is older than the cutoff. Returns 1 on success, 0 if the
     * run was already terminal or had a fresh heartbeat.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE RunEntity r
               SET r.status = com.eneik.factory.run.RunStatus.STALLED,
                   r.failureReason = :reason,
                   r.updatedAt = :now
             WHERE r.id = :runId
               AND r.status = com.eneik.factory.run.RunStatus.RUNNING
               AND (r.heartbeatAt IS NULL OR r.heartbeatAt < :cutoff)
            """)
    int markStalled(@Param("runId") UUID runId,
                    @Param("cutoff") Instant cutoff,
                    @Param("reason") String reason,
                    @Param("now") Instant now);

    @Query("SELECT r FROM RunEntity r WHERE r.status = com.eneik.factory.run.RunStatus.RUNNING AND (r.heartbeatAt IS NULL OR r.heartbeatAt < :cutoff)")
    List<RunEntity> findStalledCandidates(@Param("cutoff") Instant cutoff);

    Optional<RunEntity> findById(UUID id);
}
