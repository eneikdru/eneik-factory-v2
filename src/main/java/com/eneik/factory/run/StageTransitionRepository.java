package com.eneik.factory.run;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StageTransitionRepository extends JpaRepository<StageTransition, Long> {

    List<StageTransition> findByRunIdOrderByRecordedAtAscIdAsc(String runId);

    boolean existsByRunIdAndStage(String runId, String stage);
}
