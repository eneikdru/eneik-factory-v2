package com.eneik.retrieval;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface RetrievalRunRepository extends JpaRepository<RetrievalRun, UUID> {

    /**
     * Returns every selection of a run in descending effective-weight order,
     * with the tie-break as the deterministic secondary key.
     */
    @Query("select s from RetrievalSelection s where s.runId = :runId "
            + "order by s.effectiveWeight desc, s.tieBreak asc")
    List<RetrievalSelection> findSelectionsByRunIdOrderByWeight(@Param("runId") UUID runId);

    /**
     * Purges runs older than the retention cutoff. The FK on retrieval_selection
     * is ON DELETE CASCADE, so only the purged runs' own selections are removed;
     * newer runs keep their referential integrity.
     */
    @Modifying
    @Query("delete from RetrievalRun r where r.createdAt < :cutoff")
    int purgeOlderThan(@Param("cutoff") Instant cutoff);
}
