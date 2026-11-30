package com.eneik.factory.v2.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RunStoreTest {

    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

    private InMemoryRunStore store;

    @BeforeEach
    void setUp() {
        store = new InMemoryRunStore();
    }

    @Test
    void transitionIsRecordedWithRunStageOutcomeAndDuration() {
        store.createRun("run-1", T0);
        boolean recorded = store.recordTransition(
                "run-1", "PENDING", "stage-a", "SUCCEEDED", Duration.ofMillis(120), T0);

        assertTrue(recorded);
        assertEquals(1, store.transitionCount("run-1"));
        assertEquals("stage-a", store.lastSuccessfulStage("run-1").orElseThrow());
    }

    @Test
    void resumeUsesLastSuccessfulStageAndDoesNotRepeatIt() {
        store.createRun("run-2", T0);
        store.recordTransition("run-2", "PENDING", "stage-a", "SUCCEEDED", Duration.ofMillis(10), T0);
        store.recordTransition("run-2", "RUNNING", "stage-b", "FAILED", Duration.ofMillis(20), T0);

        Optional<String> resumeFrom = store.lastSuccessfulStage("run-2");
        assertEquals("stage-a", resumeFrom.orElseThrow());
        assertEquals(2, store.transitionCount("run-2"));
    }

    @Test
    void staleHeartbeatMarksRunStalled() {
        store.createRun("run-3", T0);
        store.recordTransition("run-3", "PENDING", "stage-a", "SUCCEEDED", Duration.ofMillis(5), T0);

        boolean stalled = store.markStalled("run-3", T0.plusSeconds(600), Duration.ofSeconds(300));

        assertTrue(stalled);
        assertEquals("STALLED", store.findRun("run-3").orElseThrow().status());
    }

    @Test
    void concurrentTransitionLosesCompareAndSwap() {
        store.createRun("run-4", T0);
        assertTrue(store.recordTransition(
                "run-4", "PENDING", "stage-a", "SUCCEEDED", Duration.ofMillis(1), T0));

        boolean second = store.recordTransition(
                "run-4", "PENDING", "stage-a", "SUCCEEDED", Duration.ofMillis(1), T0);

        assertFalse(second);
        assertEquals(1, store.transitionCount("run-4"));
    }
}
