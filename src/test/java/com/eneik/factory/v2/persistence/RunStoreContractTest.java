package com.eneik.factory.v2.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.v2.persistence.RunStore.CasResult;
import com.eneik.factory.v2.persistence.RunStore.RunStatus;
import com.eneik.factory.v2.persistence.RunStore.StageOutcome;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Verifies the run and stage-transition persistence contract: atomic transition
 * recording, resume from the last successful stage, stall detection, and
 * compare-and-swap protection against lost updates.
 *
 * <p>All timestamps are fixed constants so the test is fully reproducible.
 */
class RunStoreContractTest {

    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant T1 = Instant.parse("2026-01-01T00:00:05Z");
    private static final Instant T2 = Instant.parse("2026-01-01T00:00:10Z");
    private static final Instant T3 = Instant.parse("2026-01-01T00:00:15Z");

    private static UUID newRun(InMemoryRunStore store) {
        UUID runId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        store.createRun(runId, T0);
        return runId;
    }

    @Test
    void stageCompletionIsStoredWithRunStageOutcomeAndDuration() {
        InMemoryRunStore store = new InMemoryRunStore();
        UUID runId = newRun(store);
        assertEquals(CasResult.APPLIED,
                store.transitionStatus(runId, RunStatus.PENDING, RunStatus.RUNNING, T0));

        boolean recorded = store.recordTransition(
                runId, "build", 0, StageOutcome.SUCCEEDED, Duration.ofMillis(1200), T1);

        assertTrue(recorded);
        assertEquals(1, store.transitionCount(runId));
        assertEquals(Optional.of("build"), store.lastSuccessfulStage(runId));
    }

    @Test
    void replayOfIdenticalTransitionIsIdempotent() {
        InMemoryRunStore store = new InMemoryRunStore();
        UUID runId = newRun(store);
        store.transitionStatus(runId, RunStatus.PENDING, RunStatus.RUNNING, T0);

        assertTrue(store.recordTransition(
                runId, "build", 0, StageOutcome.SUCCEEDED, Duration.ofMillis(1200), T1));
        assertFalse(store.recordTransition(
                runId, "build", 0, StageOutcome.SUCCEEDED, Duration.ofMillis(1200), T1));

        assertEquals(1, store.transitionCount(runId));
    }

    @Test
    void resumeReadsLastSuccessfulStageAndDoesNotRepeatCompletedStages() {
        InMemoryRunStore store = new InMemoryRunStore();
        UUID runId = newRun(store);
        store.transitionStatus(runId, RunStatus.PENDING, RunStatus.RUNNING, T0);

        store.recordTransition(runId, "build", 0, StageOutcome.SUCCEEDED, Duration.ofMillis(1000), T1);
        store.recordTransition(runId, "test", 0, StageOutcome.SUCCEEDED, Duration.ofMillis(2000), T2);
        store.recordTransition(runId, "deploy", 0, StageOutcome.STARTED, Duration.ZERO, T3);

        assertEquals(Optional.of("test"), store.lastSuccessfulStage(runId));
        assertEquals(3, store.transitionCount(runId));

        // A resumed run re-attempts the in-flight stage under a new attempt number,
        // never re-recording the already completed stages.
        assertTrue(store.recordTransition(
                runId, "deploy", 1, StageOutcome.SUCCEEDED, Duration.ofMillis(500), T3));
        assertEquals(Optional.of("deploy"), store.lastSuccessfulStage(runId));
        assertEquals(4, store.transitionCount(runId));
    }

    @Test
    void stalledRunIsMarkedFailedWithStallReason() {
        InMemoryRunStore store = new InMemoryRunStore();
        UUID runId = newRun(store);
        store.transitionStatus(runId, RunStatus.PENDING, RunStatus.RUNNING, T0);

        assertEquals(CasResult.APPLIED, store.markStalled(runId, T3));
        assertEquals(RunStatus.STALLED, store.status(runId));
        assertEquals(Optional.of("STALL_TIMEOUT"), store.failureReason(runId));
    }

    @Test
    void stallMarkingIsRejectedWhenRunIsNotRunning() {
        InMemoryRunStore store = new InMemoryRunStore();
        UUID runId = newRun(store);

        assertEquals(CasResult.CONFLICT, store.markStalled(runId, T3));
        assertEquals(RunStatus.PENDING, store.status(runId));
        assertTrue(store.failureReason(runId).isEmpty());
    }

    @Test
    void concurrentStatusWritesUseCompareAndSwapAndPreventLostUpdate() {
        InMemoryRunStore store = new InMemoryRunStore();
        UUID runId = newRun(store);

        assertEquals(CasResult.APPLIED,
                store.transitionStatus(runId, RunStatus.PENDING, RunStatus.RUNNING, T0));
        // Second writer still believes the run is PENDING; its CAS must lose.
        assertEquals(CasResult.CONFLICT,
                store.transitionStatus(runId, RunStatus.PENDING, RunStatus.RUNNING, T1));
        assertEquals(RunStatus.RUNNING, store.status(runId));

        assertEquals(CasResult.APPLIED,
                store.transitionStatus(runId, RunStatus.RUNNING, RunStatus.SUCCEEDED, T2));
        // A stale RUNNING-based write must not resurrect the finished run.
        assertEquals(CasResult.CONFLICT,
                store.transitionStatus(runId, RunStatus.RUNNING, RunStatus.FAILED, T3));
        assertEquals(RunStatus.SUCCEEDED, store.status(runId));
    }

    @Test
    void statusTransitionOnUnknownRunReportsNotFound() {
        InMemoryRunStore store = new InMemoryRunStore();
        UUID unknown = UUID.fromString("00000000-0000-0000-0000-0000000000ff");

        assertEquals(CasResult.NOT_FOUND,
                store.transitionStatus(unknown, RunStatus.PENDING, RunStatus.RUNNING, T0));
        assertEquals(CasResult.NOT_FOUND, store.markStalled(unknown, T0));
    }
}
