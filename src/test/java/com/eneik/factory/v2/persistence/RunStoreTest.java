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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the run/stage-transition persistence contract.
 *
 * <p>Uses a fixed clock instant so every assertion is reproducible.
 */
class RunStoreTest {

    private static final Instant T0 = Instant.parse("2026-11-29T22:34:31Z");

    private InMemoryRunStore store;
    private UUID runId;

    @BeforeEach
    void setUp() throws Exception {
        store = new InMemoryRunStore();
        runId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        store.createRun(runId, T0);
        store.transitionStatus(runId, RunStatus.PENDING, RunStatus.RUNNING, T0);
    }

    @Test
    void successfulStageAdvancesLastSuccessfulStage() throws Exception {
        boolean recorded = store.recordTransition(
                runId, "extract", 0, StageOutcome.SUCCEEDED, Duration.ofMillis(120), T0);
        assertTrue(recorded);
        assertEquals(Optional.of("extract"), store.lastSuccessfulStage(runId));
    }

    @Test
    void replayedTransitionIsIdempotent() throws Exception {
        assertTrue(store.recordTransition(
                runId, "extract", 0, StageOutcome.SUCCEEDED, Duration.ofMillis(120), T0));
        assertFalse(store.recordTransition(
                runId, "extract", 0, StageOutcome.SUCCEEDED, Duration.ofMillis(120), T0));
        assertEquals(1, store.transitionCount(runId));
    }

    @Test
    void concurrentStatusWriteLosesNoUpdate() throws Exception {
        assertEquals(CasResult.APPLIED,
                store.transitionStatus(runId, RunStatus.RUNNING, RunStatus.SUCCEEDED, T0));
        assertEquals(CasResult.CONFLICT,
                store.transitionStatus(runId, RunStatus.RUNNING, RunStatus.FAILED, T0));
        assertEquals(RunStatus.SUCCEEDED, store.status(runId));
    }

    @Test
    void stallDetectionMarksRunningRunStalled() throws Exception {
        assertEquals(CasResult.APPLIED, store.markStalled(runId, T0));
        assertEquals(RunStatus.STALLED, store.status(runId));
        assertEquals(Optional.of("STALL_TIMEOUT"), store.failureReason(runId));
    }
}
