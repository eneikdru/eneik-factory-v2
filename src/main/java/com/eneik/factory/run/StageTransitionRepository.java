package com.eneik.factory.run;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Append-only history of stage transitions for a run. */
public interface StageTransitionRepository extends JpaRepository<StageTransition, UUID> {

    List<StageTransition> findByRunIdOrderByRecordedAtAsc(UUID runId);
}
