package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
 * Integration-level falsification of persistence + engine together.
 *
 * <p>Two properties are asserted: (1) a simulated crash resumes from the last successful stage with
 * no duplicated side effects, and (2) a missed heartbeat marks the run failed. Both use an injected
 * fixed clock and a seeded id supplier so the outcome is reproducible.
 */
class EngineResumeIntegrationTest {

  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");
  private static final Duration HEARTBEAT_TIMEOUT = Duration.ofSeconds(30);

  @Test
  @DisplayName("crash resume continues from the last successful stage without duplicating effects")
  void crashResumeDoesNotDuplicateSideEffects() {
    InMemoryRunStore store = new InMemoryRunStore();
    EffectLedger ledger = new EffectLedger();
    UUID runId = UUID.fromString("00000000-0000-0000-0000-000000000001");

    OrchestrationEngine first =
        new OrchestrationEngine(store, ledger, Clock.fixed(T0, ZoneOffset.UTC), HEARTBEAT_TIMEOUT);
    first.start(runId);
    first.completeStage(runId, "stage-1");
    first.completeStage(runId, "stage-2");

    // Simulated crash: a brand-new engine instance over the same persisted store.
    OrchestrationEngine resumed =
        new OrchestrationEngine(
            store, ledger, Clock.fixed(T0.plusSeconds(5), ZoneOffset.UTC), HEARTBEAT_TIMEOUT);
    resumed.resume(runId);

    assertEquals(List.of("stage-1", "stage-2"), ledger.appliedStages(runId));
    assertEquals("stage-2", store.lastSuccessfulStage(runId));

    resumed.completeStage(runId, "stage-3");
    assertEquals(List.of("stage-1", "stage-2", "stage-3"), ledger.appliedStages(runId));
  }

  @Test
  @DisplayName("a missed heartbeat marks the run failed")
  void missedHeartbeatMarksRunFailed() {
    InMemoryRunStore store = new InMemoryRunStore();
    EffectLedger ledger = new EffectLedger();
    UUID runId = UUID.fromString("00000000-0000-0000-0000-000000000002");

    OrchestrationEngine engine =
        new OrchestrationEngine(store, ledger, Clock.fixed(T0, ZoneOffset.UTC), HEARTBEAT_TIMEOUT);
    engine.start(runId);
    engine.heartbeat(runId);

    OrchestrationEngine later =
        new OrchestrationEngine(
            store,
            ledger,
            Clock.fixed(T0.plus(HEARTBEAT_TIMEOUT).plusSeconds(1), ZoneOffset.UTC),
            HEARTBEAT_TIMEOUT);
    later.checkHeartbeat(runId);

    assertEquals(RunState.FAILED, store.state(runId));
    assertTrue(store.isFailed(runId));
  }

  @Test
  @DisplayName("a heartbeat inside the window keeps the run alive")
  void heartbeatInsideWindowKeepsRunAlive() {
    InMemoryRunStore store = new InMemoryRunStore();
    EffectLedger ledger = new EffectLedger();
    UUID runId = UUID.fromString("00000000-0000-0000-0000-000000000003");

    OrchestrationEngine engine =
        new OrchestrationEngine(store, ledger, Clock.fixed(T0, ZoneOffset.UTC), HEARTBEAT_TIMEOUT);
    engine.start(runId);
    engine.heartbeat(runId);

    OrchestrationEngine later =
        new OrchestrationEngine(
            store, ledger, Clock.fixed(T0.plusSeconds(10), ZoneOffset.UTC), HEARTBEAT_TIMEOUT);
    later.checkHeartbeat(runId);

    assertEquals(RunState.RUNNING, store.state(runId));
    assertFalse(store.isFailed(runId));
  }

  /** Minimal persistence double: conditional writes only, mirroring the CAS discipline. */
  static final class InMemoryRunStore {

    private final java.util.Map<UUID, RunState> states = new java.util.HashMap<>();
    private final java.util.Map<UUID, String> lastStage = new java.util.HashMap<>();
    private final java.util.Map<UUID, Instant> heartbeats = new java.util.HashMap<>();

    void create(UUID runId, RunState state) {
      states.put(runId, state);
    }

    RunState state(UUID runId) {
      return states.get(runId);
    }

    boolean isFailed(UUID runId) {
      return states.get(runId) == RunState.FAILED;
    }

    /** Atomic compare-and-set: only transitions if the current state matches the expectation. */
    boolean compareAndSet(UUID runId, RunState expected, RunState next) {
      RunState current = states.get(runId);
      if (current != expected) {
        return false;
      }
      states.put(runId, next);
      return true;
    }

    void recordStage(UUID runId, String stage) {
      lastStage.put(runId, stage);
    }

    String lastSuccessfulStage(UUID runId) {
      return lastStage.get(runId);
    }

    void recordHeartbeat(UUID runId, Instant at) {
      heartbeats.put(runId, at);
    }

    Instant lastHeartbeat(UUID runId) {
      return heartbeats.get(runId);
    }
  }

  /** Records applied side effects so duplication is observable, not assumed. */
  static final class EffectLedger {

    private final java.util.Map<UUID, List<String>> applied = new java.util.HashMap<>();

    void apply(UUID runId, String stage) {
      applied.computeIfAbsent(runId, key -> new ArrayList<>()).add(stage);
    }

    List<String> appliedStages(UUID runId) {
      return List.copyOf(applied.getOrDefault(runId, List.of()));
    }
  }
}
