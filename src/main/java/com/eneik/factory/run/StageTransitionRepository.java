package com.eneik.factory.run;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence port for the authoritative stage-transition history. */
public interface StageTransitionRepository extends JpaRepository<StageTransitionEntity, Long> {

    List<StageTransitionEntity> findByRunIdOrderBySequenceNumberAsc(UUID runId);

    @Query("SELECT COALESCE(MAX(t.sequenceNumber), 0) FROM StageTransitionEntity t WHERE t.runId = :runId")
    int findMaxSequenceNumber(@Param("runId") UUID runId);

    @Query("""
            SELECT t FROM StageTransitionEntity t
             WHERE t.runId = :runId
               AND t.outcome = com.eneik.factory.run.StageOutcome.SUCCEEDED
             ORDER BY t.sequenceNumber DESC
            """)
    List<StageTransitionEntity> findSucceededByRunIdDesc(@Param("runId") UUID runId);

    default Optional<StageTransitionEntity> findLastSucceeded(UUID runId) {
        List<StageTransitionEntity> succeeded = findSucceededByRunIdDesc(runId);
        return succeeded.isEmpty() ? Optional.empty() : Optional.of(succeeded.get(0));
    }
}
