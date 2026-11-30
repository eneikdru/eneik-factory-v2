package com.eneik.factory.v2.persistence;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunPersistenceTest {

    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

    private EntityManagerFactory factory;
    private EntityManager entityManager;
    private RunRepository repository;

    @BeforeEach
    void setUp() {
        factory = Persistence.createEntityManagerFactory("run-persistence-test");
        entityManager = factory.createEntityManager();
        repository = new RunRepository(entityManager);
    }

    @AfterEach
    void tearDown() {
        if (entityManager.isOpen()) {
            entityManager.close();
        }
        factory.close();
    }

    @Test
    void recordsTransitionWithRunIdStageOutcomeAndDuration() {
        entityManager.getTransaction().begin();
        repository.create("run-1", T0);
        repository.recordTransition("run-1", "BUILD", 1, "SUCCEEDED", 1200L, T0.plusSeconds(1));
        entityManager.getTransaction().commit();

        List<RunStageTransitionEntity> transitions = repository.transitionsOf("run-1");
        assertEquals(1, transitions.size());
        RunStageTransitionEntity transition = transitions.get(0);
        assertEquals("run-1", transition.getRunId());
        assertEquals("BUILD", transition.getStage());
        assertEquals("SUCCEEDED", transition.getOutcome());
        assertEquals(1200L, transition.getDurationMs());
    }

    @Test
    void resumeReadsLastSuccessfulStage() {
        entityManager.getTransaction().begin();
        repository.create("run-2", T0);
        repository.recordTransition("run-2", "BUILD", 1, "SUCCEEDED", 10L, T0.plusSeconds(1));
        repository.recordTransition("run-2", "TEST", 1, "SUCCEEDED", 20L, T0.plusSeconds(2));
        repository.recordTransition("run-2", "DEPLOY", 1, "FAILED", 30L, T0.plusSeconds(3));
        entityManager.getTransaction().commit();

        assertEquals("TEST", repository.lastSuccessfulStage("run-2").orElseThrow());
    }

    @Test
    void repeatedStageWriteIsRejectedByUniqueConstraint() {
        entityManager.getTransaction().begin();
        repository.create("run-3", T0);
        repository.recordTransition("run-3", "BUILD", 1, "SUCCEEDED", 10L, T0.plusSeconds(1));
        entityManager.getTransaction().commit();

        entityManager.getTransaction().begin();
        repository.recordTransition("run-3", "BUILD", 1, "SUCCEEDED", 10L, T0.plusSeconds(2));
        assertThrows(RuntimeException.class, () -> entityManager.getTransaction().commit());
        if (entityManager.getTransaction().isActive()) {
            entityManager.getTransaction().rollback();
        }
    }

    @Test
    void stalledRunIsDetectedAndMarkedFailedOnce() {
        entityManager.getTransaction().begin();
        repository.create("run-4", T0);
        entityManager.getTransaction().commit();

        List<RunEntity> stalled = repository.findStalled(T0.plusSeconds(60));
        assertEquals(1, stalled.size());

        entityManager.getTransaction().begin();
        int changed = repository.markFailedIfRunning("run-4", "STALL", T0.plusSeconds(61));
        entityManager.getTransaction().commit();
        assertEquals(1, changed);

        entityManager.getTransaction().begin();
        int secondAttempt = repository.markFailedIfRunning("run-4", "STALL", T0.plusSeconds(62));
        entityManager.getTransaction().commit();
        assertEquals(0, secondAttempt, "terminal state must not be overwritten");
        assertTrue(repository.find("run-4").orElseThrow().getStatus().equals("FAILED"));
    }
}
