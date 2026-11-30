package com.eneik.factory.run;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence access for runs.
 *
 * <p>State transitions use atomically-guarded updates
 * ({@code UPDATE ... WHERE id = ? AND status = ?}) rather than a plain
 * read-then-save, so a concurrent writer cannot resurrect a run that has
 * already reached a terminal state.</p>
 */
public interface RunRepository extends JpaRepository<RunEntity, UUID> {

    @Modifying
    @Query("update RunEntity r set r.status = :next, r.updatedAt = :now "
            + "where r.id = :id and r.status = :expected")
    int compareAndSetStatus(@Param("id") UUID id,
                            @Param("expected") RunStatus expected,
                            @Param("next") RunStatus next,
                            @Param("now") Instant now);

    @Modifying
    @Query("update RunEntity r set r.lastHeartbeatAt = :now, r.updatedAt = :now "
            + "where r.id = :id and r.status = :expected")
    int heartbeat(@Param("id") UUID id,
                  @Param("expected") RunStatus expected,
                  @Param("now") Instant now);

    @Query("select r from RunEntity r where r.status = :status and r.lastHeartbeatAt < :cutoff")
    List<RunEntity> findStalled(@Param("status") RunStatus status,
                                @Param("cutoff") Instant cutoff);

    Optional<RunEntity> findById(UUID id);
}
