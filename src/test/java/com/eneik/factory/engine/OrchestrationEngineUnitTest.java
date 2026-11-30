package com.eneik.factory.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Unit coverage: happy path, retry exhaustion, illegal transitions, terminal guard. */
class OrchestrationEngineUnitTest {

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

    private static OrchestrationEngine engine(RunStore store, StageExecutor executor,
                                              Clock clock, int maxAttempts) {
        return new OrchestrationEngine(store, executor, clock, maxAttempts, 1_000L);
    }

    @Test
    void happyPathCompletesAllStages() {
        InMemoryRunStore store = new InMemoryRunStore();
        FixedClock clock = new FixedClock(0L);
        AtomicInteger calls = new AtomicInteger();
        OrchestrationEngine engine = engine(store, (id, stage) -> calls.incrementAndGet(), clock, 3);

        engine.start("run-1");
        RunRecord record = engine.run("run-1");

        assertEquals(RunState.COMPLETED, record.getState());
        assertEquals(Stage.values().length, calls.get());
        assertEquals(Stage.values().length, record.getCompletedStages().size());
    }

    @Test
    void retryExhaustionFailsTheRun() {
        InMemoryRunStore store = new InMemoryRunStore();
        FixedClock clock = new FixedClock(0L);
        AtomicInteger calls = new AtomicInteger();
        OrchestrationEngine engine = engine(store, (id, stage) -> {
            calls.incrementAndGet();
            throw new IllegalStateException("boom");
        }, clock, 3);

        engine.start("run-2");
        RunRecord record = engine.run("run-2");

        assertEquals(RunState.FAILED, record.getState());
        assertEquals(3, calls.get());
        assertEquals(3, record.getAttempts());
    }

    @Test
    void retryAfterFailureResumesFromFirstIncompleteStage() {
        InMemoryRunStore store = new InMemoryRunStore();
        FixedClock clock = new FixedClock(0L);
        AtomicInteger calls = new AtomicInteger();
        OrchestrationEngine engine = engine(store, (id, stage) -> {
            if (stage == Stage.EXECUTE && calls.incrementAndGet() <= 3) {
                throw new IllegalStateException("transient");
            }
        }, clock, 3);

        engine.start("run-3");
        assertEquals(RunState.FAILED, engine.run("run-3").getState());

        engine.retry("run-3");
        RunRecord record = engine.run("run-3");

        assertEquals(RunState.COMPLETED, record.getState());
        assertTrue(record.getCompletedStages().contains(Stage.PREPARE));
        assertTrue(record.getCompletedStages().contains(Stage.EXECUTE));
        assertTrue(record.getCompletedStages().contains(Stage.FINALIZE));
    }

    @Test
    void illegalTransitionIsRejected() {
        InMemoryRunStore store = new InMemoryRunStore();
        FixedClock clock = new FixedClock(0L);
        OrchestrationEngine engine = engine(store, (id, stage) -> { }, clock, 1);

        engine.start("run-4");
        engine.run("run-4");

        assertThrows(IllegalTransitionException.class, () -> engine.retry("run-4"));
    }

    @Test
    void terminalRunIsNotResurrectedByConcurrentWriter() {
        InMemoryRunStore store = new InMemoryRunStore();
        FixedClock clock = new FixedClock(0L);
        OrchestrationEngine engine = engine(store, (id, stage) -> { }, clock, 1);

        engine.start("run-5");
        engine.run("run-5");

        assertTrue(!store.compareAndSetState("run-5", RunState.RUNNING, RunState.RUNNING));
        assertEquals(RunState.COMPLETED, store.find("run-5").orElseThrow().getState());
    }
}
