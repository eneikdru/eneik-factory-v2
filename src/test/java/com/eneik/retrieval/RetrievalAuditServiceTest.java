package com.eneik.retrieval;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@Import({RetrievalAuditService.class, RetrievalClockConfig.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate"
})
class RetrievalAuditServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-11-29T22:34:29Z");

    @Autowired
    private RetrievalAuditService service;

    @Autowired
    private RetrievalRunRepository repository;

    @Autowired
    private TestEntityManager entityManager;

    @Test
    void storesSelectionsWithWeightsAndTieBreak() {
        UUID runId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        List<RetrievalSelection> selections = List.of(
                new RetrievalSelection("SLOT-03", 5.0, "ENT-007", 1),
                new RetrievalSelection("SLOT-01", 2.5, "ENT-002", 2));

        service.recordRun(runId, "calibration query", selections, null);
        entityManager.flush();
        entityManager.clear();

        RetrievalRun stored = repository.findById(runId).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(RetrievalRunStatus.COMPLETED);
        assertThat(stored.getFailedSlotId()).isNull();

        List<RetrievalSelection> ordered = service.selectionsForRun(runId);
        assertThat(ordered).hasSize(2);
        assertThat(ordered.get(0).getSlotId()).isEqualTo("SLOT-03");
        assertThat(ordered.get(0).getEffectiveWeight()).isEqualTo(5.0);
        assertThat(ordered.get(0).getTieBreak()).isEqualTo("ENT-007");
        assertThat(ordered.get(1).getSlotId()).isEqualTo("SLOT-01");
    }

    @Test
    void failedSlotLoadMarksRunDegradedNotFailed() {
        UUID runId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        List<RetrievalSelection> selections = List.of(
                new RetrievalSelection("SLOT-05", 1.0, "ENT-011", 1));

        service.recordRun(runId, "degraded query", selections, "SLOT-09");
        entityManager.flush();
        entityManager.clear();

        RetrievalRun stored = repository.findById(runId).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(RetrievalRunStatus.DEGRADED);
        assertThat(stored.getFailedSlotId()).isEqualTo("SLOT-09");
    }

    @Test
    void purgeRemovesOldRunsAndTheirSelectionsOnly() {
        UUID oldRun = UUID.fromString("00000000-0000-0000-0000-000000000003");
        UUID newRun = UUID.fromString("00000000-0000-0000-0000-000000000004");

        service.recordRun(oldRun, "old", List.of(
                new RetrievalSelection("SLOT-01", 1.0, "ENT-001", 1)), null);
        service.recordRun(newRun, "new", List.of(
                new RetrievalSelection("SLOT-02", 2.5, "ENT-002", 1)), null);
        entityManager.flush();

        // Force the old run's created_at into the past via a direct update.
        entityManager.getEntityManager()
                .createQuery("update RetrievalRun r set r.createdAt = :past where r.runId = :id")
                .setParameter("past", FIXED_NOW.minusSeconds(60L * 60L * 24L * 400L))
                .setParameter("id", oldRun)
                .executeUpdate();
        entityManager.flush();
        entityManager.clear();

        int purged = service.purgeExpired(365);
        entityManager.flush();
        entityManager.clear();

        assertThat(purged).isEqualTo(1);
        assertThat(repository.findById(oldRun)).isEmpty();
        assertThat(repository.findById(newRun)).isPresent();
        assertThat(service.selectionsForRun(newRun)).hasSize(1);
    }
}
