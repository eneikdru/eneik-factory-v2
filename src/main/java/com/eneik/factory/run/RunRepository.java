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
 * Repository for runs. Every state-changing operation is expressed as a
 * conditional UPDATE so that a concurrent writer cannot resurrect or
 * duplicate work that already finished (compare-and-swap semantics).
 */
public interface RunRepository extends JpaRepository<Run, UUID> {

    /**
     * Atomically records a successful stage completion. Only applies while the
     * run is still RUNNING; returns 1 when the write landed, 0 when a
     * concurrent writer already moved the run out of RUNNING.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Run r set r.lastCompletedStage = :stage, r.lastHeartbeatAt = :at "
            + "where r.id = :id and r.status = com.eneik.factory.run.RunStatus.RUNNING")
    int recordStageCompletion(@Param("id") UUID id,
                              @Param("stage") String stage,
                              @Param("at") Instant at);

    /** Atomically refreshes the heartbeat of a still-running run. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Run r set r.lastHeartbeatAt = :at "
            + "where r.id = :id and r.status = com.eneik.factory.run.RunStatus.RUNNING")
    int recordHeartbeat(@Param("id") UUID id, @Param("at") Instant at);

    /**
     * Atomically moves a run to a terminal status. Guarded on the current
     * status so that two concurrent terminal transitions cannot both win.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Run r set r.status = :to, r.failureReason = :reason "
            + "where r.id = :id and r.status = :from")
    int transitionStatus(@Param("id") UUID id,
                         @Param("from") RunStatus from,
                         @Param("to") RunStatus to,
                         @Param("reason") String reason);

    /** Runs still RUNNING whose last heartbeat is older than the cutoff. */
    @Query("select r from Run r where r.status = com.eneik.factory.run.RunStatus.RUNNING "
            + "and r.lastHeartbeatAt < :cutoff")
    List<Run> findStalled(@Param("cutoff") Instant cutoff);

    Optional<Run> findById(UUID id);
}
