package com.eneik.factory.retrieval;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RetrievalSelectionRepository extends JpaRepository<RetrievalSelection, Long> {

    List<RetrievalSelection> findByRunIdOrderByEffectiveWeightDesc(String runId);
}
