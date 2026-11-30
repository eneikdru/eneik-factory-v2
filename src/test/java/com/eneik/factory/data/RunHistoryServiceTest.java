package com.eneik.factory.data;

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
import org.junit.jupiter.api.Test;

class RunHistoryServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-11-29T22:34:31Z");

    private static Clock fixedClock(Instant instant) {
        return Clock.fixed(instant, ZoneOffset.UTC);
    }

    private static RunHistoryService service(Instant now) {
        return new RunHistoryService(
                new InMemoryRunStageTransitionRepository(),
                fixedClock(now),
                Duration.ofMinutes(5));
    }

    @Test
    void recordsTransitionWithRunStageOutcomeAndDuration() {
        RunHistoryService service = service(FIXED_NOW);

        RunStageTransition stored = service.recordStage(
                "run-1", "build", RunStageTransition.Outcome.SUCCEEDED, 1234L);

        assertEquals("run-1", stored.runId());
        assertEquals("build", stored.stage());
        assertEquals(RunStageTransition.Outcome.SUCCEEDED, stored.outcome());
        assertEquals(1234L, stored.durationMillis());
        assertEquals(FIXED_NOW, stored.recordedAt());
    }

    @Test
    void resumesFromLastSuccessfulStageAndDoesNotRepeatCompletedStage() {
        RunHistoryService service = service(FIXED_NOW);
        service.recordStage("run-1", "build", RunStageTransition.Outcome.SUCCEEDED, 10L);
        service.recordStage("run-1", "test", RunStageTransition.Outcome.FAILED, 20L);

        Optional<String> resume = service.resumeStage("run-1");

        assertEquals(Optional.of("build"), resume);
        assertThrows(
                DuplicateStageException.class,
                () -> service.recordStage(
                        "run-1", "build", RunStageTransition.Outcome.SUCCEEDED, 10L));
    }

    @Test
    void marksRunFailedWhenHeartbeatExceedsTimeout() {
        RunHistoryService service = service(FIXED_NOW);
        service.recordStage("run-1", "build", RunStageTransition.Outcome.SUCCEEDED, 10L);

        boolean stalled = service.detectStall("run-1");

        assertTrue(stalled);
        RunState state = service.runState("run-1").orElseThrow();
        assertEquals(RunState.Status.FAILED, state.status());
        assertEquals(RunHistoryService.STALL_REASON, state.failureReason());
    }

    @Test
    void doesNotMarkStalledWhenHeartbeatIsFresh() {
        RunHistoryService service = service(FIXED_NOW);
        service.recordStage("run-1", "build", RunStageTransition.Outcome.SUCCEEDED, 10L);
        assertTrue(service.heartbeat("run-1"));

        assertFalse(service.detectStall("run-1"));
        assertEquals(
                RunState.Status.RUNNING,
                service.runState("run-1").orElseThrow().status());
    }

    @Test
    void concurrentDuplicateStageWriteIsRejectedByCompareAndSwap() {
        RunHistoryService service = service(FIXED_NOW);
        service.recordStage("run-1", "build", RunStageTransition.Outcome.SUCCEEDED, 10L);

        assertThrows(
                DuplicateStageException.class,
                () -> service.recordStage(
                        "run-1", "build", RunStageTransition.Outcome.SUCCEEDED, 99L));

        List<RunStageTransition> history = service.history("run-1");
        assertEquals(1, history.size());
        assertEquals(10L, history.get(0).durationMillis());
    }

    @Test
    void historyIsOrderedBySequence() {
        RunHistoryService service = service(FIXED_NOW);
        service.recordStage("run-1", "build", RunStageTransition.Outcome.SUCCEEDED, 10L);
        service.recordStage("run-1", "test", RunStageTransition.Outcome.SUCCEEDED, 20L);
        service.recordStage("run-1", "deploy", RunStageTransition.Outcome.FAILED, 30L);

        List<RunStageTransition> history = service.history("run-1");

        assertEquals(3, history.size());
        assertEquals("build", history.get(0).stage());
        assertEquals("test", history.get(1).stage());
        assertEquals("deploy", history.get(2).stage());
        assertEquals(0L, history.get(0).sequenceNo());
        assertEquals(2L, history.get(2).sequenceNo());
    }
}
