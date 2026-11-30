package com.eneik.factory.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Integration coverage: persistence + engine together. A simulated crash resumes
 * from the last successful stage with no duplicated side effects, and a missed
 * heartbeat marks the run failed.
 */
class OrchestrationEngineIntegrationTest {

    private static final class FixedClock implements Clock {
        private long now;

        FixedClock(long now) {
            this.now = now;
        }

        void advance(long millis) {
            now += millis;
        }

        @Override
        public long nowMillis() {
            return now;
        }
    }

    @Test
    void crashResumesFromLastSuccessfulStageWithoutDuplicatedSideEffects() {
        InMemoryRunStore store = new InMemoryRunStore();
        FixedClock clock = new FixedClock(0L);
        List<String> sideEffects = new ArrayList<>();

        StageExecutor crashing = (runId, stage) -> {
            if (stage == Stage.EXECUTE) {
                throw new IllegalStateException("simulated crash");
            }
            sideEffects.add(runId + ":" + stage.name());
        };
        OrchestrationEngine first = new OrchestrationEngine(store, crashing, clock, 1, 1_000L);
        first.start("run-crash");
        assertEquals(RunState.FAILED, first.run("run-crash").getState());
        assertEquals(List.of("run-crash:PREPARE"), sideEffects);

        StageExecutor healthy = (runId, stage) -> sideEffects.add(runId + ":" + stage.name());
        OrchestrationEngine second = new OrchestrationEngine(store, healthy, clock, 1, 1_000L);
        second.retry("run-crash");
        RunRecord record = second.run("run-crash");

        assertEquals(RunState.COMPLETED, record.getState());
        assertEquals(List.of("run-crash:PREPARE", "run-crash:EXECUTE", "run-crash:FINALIZE"),
                sideEffects);
    }

    @Test
    void missedHeartbeatMarksRunFailed() {
        InMemoryRunStore store = new InMemoryRunStore();
        FixedClock clock = new FixedClock(0L);
        OrchestrationEngine engine = new OrchestrationEngine(
                store, (id, stage) -> { }, clock, 1, 1_000L);

        engine.start("run-hb");
        clock.advance(5_000L);

        assertTrue(engine.checkHeartbeat("run-hb"));
        assertEquals(RunState.FAILED, store.find("run-hb").orElseThrow().getState());
    }

    @Test
    void freshHeartbeatDoesNotFailRun() {
        InMemoryRunStore store = new InMemoryRunStore();
        FixedClock clock = new FixedClock(0L);
        OrchestrationEngine engine = new OrchestrationEngine(
                store, (id, stage) -> { }, clock, 1, 1_000L);

        engine.start("run-hb-ok");
        clock.advance(500L);

        assertFalse(engine.checkHeartbeat("run-hb-ok"));
        assertEquals(RunState.RUNNING, store.find("run-hb-ok").orElseThrow().getState());
    }
}
