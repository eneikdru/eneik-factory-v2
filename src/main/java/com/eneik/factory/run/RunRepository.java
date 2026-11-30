package com.eneik.factory.run;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RunRepository extends JpaRepository<Run, String> {

    /**
     * Atomically advance the run's current stage. Guarded on status = RUNNING so
     * a concurrent completion/failure cannot be silently overwritten.
     *
     * @return 1 when the row was advanced, 0 when the guard rejected the write
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Run r set r.currentStage = :stage, r.lastHeartbeat = :now, r.updatedAt = :now "
            + "where r.id = :id and r.status = com.eneik.factory.run.RunStatus.RUNNING")
    int advanceStage(@Param("id") String id, @Param("stage") String stage, @Param("now") Instant now);

    /**
     * Atomically move a RUNNING run to COMPLETED.
     *
     * @return 1 when the transition happened, 0 when the run was not RUNNING
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Run r set r.status = com.eneik.factory.run.RunStatus.COMPLETED, r.updatedAt = :now "
            + "where r.id = :id and r.status = com.eneik.factory.run.RunStatus.RUNNING")
    int complete(@Param("id") String id, @Param("now") Instant now);

    /**
     * Atomically move a RUNNING run to FAILED with a reason.
     *
     * @return 1 when the transition happened, 0 when the run was not RUNNING
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Run r set r.status = com.eneik.factory.run.RunStatus.FAILED, "
            + "r.failureReason = :reason, r.updatedAt = :now "
            + "where r.id = :id and r.status = com.eneik.factory.run.RunStatus.RUNNING")
    int fail(@Param("id") String id, @Param("reason") String reason, @Param("now") Instant now);

    /** Runs still RUNNING whose last heartbeat is older than the cutoff. */
    @Query("select r from Run r where r.status = com.eneik.factory.run.RunStatus.RUNNING "
            + "and r.lastHeartbeat < :cutoff")
    List<Run> findStalled(@Param("cutoff") Instant cutoff);

    Optional<Run> findByIdAndStatus(String id, RunStatus status);
}
