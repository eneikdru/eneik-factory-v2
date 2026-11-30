package com.eneik.factory.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * End-to-end operator journey: start, fail, retry through the operator surface.
 * Each state change must be visible in the ordered event log, so the operator
 * view never depends on a refresh to become consistent.
 */
class OperatorJourneyE2ETest {

    private static final class FixedClock implements Clock {
        private long now;

        FixedClock(long now) {
            this.now = now;
        }

        @Override
        public long nowMillis() {
            return now;
        }
    }

    @Test
    void operatorSeesEveryStateChangeAcrossStartFailRetry() {
        InMemoryRunStore store = new InMemoryRunStore();
        FixedClock clock = new FixedClock(0L);
        boolean[] failExecute = {true};

        StageExecutor executor = (runId, stage) -> {
            if (stage == Stage.EXECUTE && failExecute[0]) {
                throw new IllegalStateException("operator-visible failure");
            }
        };
        OrchestrationEngine engine = new OrchestrationEngine(store, executor, clock, 1, 1_000L);
        OperatorSurface surface = new OperatorSurface(engine, store);

        assertEquals(RunState.RUNNING, surface.start("run-e2e"));
        assertEquals(RunState.FAILED, surface.run("run-e2e"));
        assertEquals(RunState.FAILED, surface.currentState("run-e2e"));

        failExecute[0] = false;
        assertEquals(RunState.RUNNING, surface.retry("run-e2e"));
        assertEquals(RunState.COMPLETED, surface.run("run-e2e"));
        assertEquals(RunState.COMPLETED, surface.currentState("run-e2e"));

        List<String> log = surface.eventLog();
        assertEquals(List.of(
                "run-e2e:RUNNING",
                "run-e2e:FAILED",
                "run-e2e:RUNNING",
                "run-e2e:COMPLETED"), log);
        assertTrue(log.size() == 4);
    }
}
