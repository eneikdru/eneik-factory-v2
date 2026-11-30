package com.eneik.factory.runs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RunHistoryServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-11-29T22:34:31Z");

    private InMemoryRunHistoryRepository repository;
    private RunHistoryService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryRunHistoryRepository();
        service = new RunHistoryService(repository, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
    }

    @Test
    void stageCompletionStoresRunIdStageOutcomeAndDuration() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);

        StageTransition transition = service.completeStage(runId, "build", StageOutcome.SUCCEEDED, 1234L);

        assertEquals(runId, transition.runId());
        assertEquals("build", transition.stage());
        assertEquals(StageOutcome.SUCCEEDED, transition.outcome());
        assertEquals(1234L, transition.durationMillis());
        assertEquals(FIXED_NOW, transition.recordedAt());
        assertEquals(1, service.history(runId).size());
    }

    @Test
    void resumeReturnsLastSuccessfulStageAndDoesNotRepeatCompletedStages() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);
        service.completeStage(runId, "build", StageOutcome.SUCCEEDED, 10L);
        service.completeStage(runId, "test", StageOutcome.SUCCEEDED, 20L);

        Optional<String> resume = service.resumeStage(runId);

        assertEquals(Optional.of("test"), resume);
        assertThrows(RunHistoryException.class,
                () -> service.completeStage(runId, "test", StageOutcome.SUCCEEDED, 20L));
    }

    @Test
    void failedStageIsNotUsedAsResumePoint() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);
        service.completeStage(runId, "build", StageOutcome.SUCCEEDED, 10L);
        service.completeStage(runId, "test", StageOutcome.FAILED, 20L);

        assertEquals(Optional.of("build"), service.resumeStage(runId));
    }

    @Test
    void stalledRunIsMarkedFailedWithStallReason() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);

        List<UUID> failed = service.detectAndFailStalledRuns(Duration.ofMinutes(5));

        assertEquals(List.of(runId), failed);
        RunRecord record = repository.findRun(runId).orElseThrow();
        assertEquals(RunStatus.FAILED, record.status());
        assertTrue(record.failureReason().startsWith("stalled:"));
    }

    @Test
    void freshRunIsNotTreatedAsStalled() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);

        assertTrue(service.detectAndFailStalledRuns(Duration.ofMinutes(5)).isEmpty());
    }

    @Test
    void concurrentStageWritesCannotLoseAnUpdate() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);

        service.completeStage(runId, "build", StageOutcome.SUCCEEDED, 10L);
        service.completeRun(runId);

        assertThrows(RunHistoryException.class,
                () -> service.completeStage(runId, "test", StageOutcome.SUCCEEDED, 20L));
        assertEquals(1, service.history(runId).size());
    }

    @Test
    void terminalRunCannotBeMarkedFailedAgain() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);
        assertTrue(service.completeRun(runId));

        assertFalse(repository.markFailedIfRunning(runId, "late", FIXED_NOW));
        assertEquals(RunStatus.COMPLETED, repository.findRun(runId).orElseThrow().status());
    }
}
