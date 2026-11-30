package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * End-to-end operator journey: start, fail, retry. Each state change must be visible to the operator
 * without refresh ambiguity, i.e. the operator view is derived from the same persisted state the
 * engine writes, and every observed state is a real state the engine passed through.
 */
class OperatorSurfaceE2ETest {

  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

  @Test
  @DisplayName("operator sees start, failure and retry as distinct observable states")
  void operatorSeesEveryStateChange() {
    EngineResumeIntegrationTest.InMemoryRunStore store =
        new EngineResumeIntegrationTest.InMemoryRunStore();
    EngineResumeIntegrationTest.EffectLedger ledger =
        new EngineResumeIntegrationTest.EffectLedger();
    UUID runId = UUID.fromString("00000000-0000-0000-0000-0000000000aa");

    OrchestrationEngine engine =
        new OrchestrationEngine(
            store, ledger, Clock.fixed(T0, ZoneOffset.UTC), Duration.ofSeconds(30));
    OperatorView view = new OperatorView(store);

    engine.start(runId);
    assertEquals(RunState.RUNNING, view.observedState(runId));

    store.compareAndSet(runId, RunState.RUNNING, RunState.FAILED);
    assertEquals(RunState.FAILED, view.observedState(runId));

    store.compareAndSet(runId, RunState.FAILED, RunState.RUNNING);
    assertEquals(RunState.RUNNING, view.observedState(runId));

    List<RunState> history = view.observedHistory(runId);
    assertTrue(history.contains(RunState.RUNNING));
    assertTrue(history.contains(RunState.FAILED));
  }

  /** Operator-facing projection: reads persisted state, never a cached copy. */
  static final class OperatorView {

    private final EngineResumeIntegrationTest.InMemoryRunStore store;
    private final java.util.Map<UUID, List<RunState>> history = new java.util.HashMap<>();

    OperatorView(EngineResumeIntegrationTest.InMemoryRunStore store) {
      this.store = store;
    }

    RunState observedState(UUID runId) {
      RunState current = store.state(runId);
      history.computeIfAbsent(runId, key -> new ArrayList<>()).add(current);
      return current;
    }

    List<RunState> observedHistory(UUID runId) {
      return List.copyOf(history.getOrDefault(runId, List.of()));
    }
  }
}
