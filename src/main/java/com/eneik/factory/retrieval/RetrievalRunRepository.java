package com.eneik.factory.retrieval;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RetrievalRunRepository extends JpaRepository<RetrievalRun, String> {

    @Modifying
    @Query("delete from RetrievalSelection s where s.runId in "
            + "(select r.runId from RetrievalRun r where r.createdAt < :cutoff)")
    int deleteSelectionsOlderThan(@Param("cutoff") Instant cutoff);

    @Modifying
    @Query("delete from RetrievalRun r where r.createdAt < :cutoff")
    int deleteRunsOlderThan(@Param("cutoff") Instant cutoff);
}
