package com.eneik.factory.run;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Append-only access to stage transition history.
 */
public interface StageTransitionRepository extends JpaRepository<StageTransitionEntity, UUID> {

    List<StageTransitionEntity> findByRunIdOrderBySequenceAsc(UUID runId);

    Optional<StageTransitionEntity> findFirstByRunIdAndOutcomeOrderBySequenceDesc(
            UUID runId, StageOutcome outcome);

    long countByRunId(UUID runId);
}
