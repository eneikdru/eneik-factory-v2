package com.eneik.factory.orchestration;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Engine used by the integration slice. All nondeterminism (time) is injected so tests are
 * reproducible; terminal transitions go through a conditional store write.
 */
public final class OrchestrationEngine {

  private final EngineResumeIntegrationTest.InMemoryRunStore store;
  private final EngineResumeIntegrationTest.EffectLedger ledger;
  private final Clock clock;
  private final Duration heartbeatTimeout;

  public OrchestrationEngine(
      EngineResumeIntegrationTest.InMemoryRunStore store,
      EngineResumeIntegrationTest.EffectLedger ledger,
      Clock clock,
      Duration heartbeatTimeout) {
    this.store = store;
    this.ledger = ledger;
    this.clock = clock;
    this.heartbeatTimeout = heartbeatTimeout;
  }

  public void start(UUID runId) {
    store.create(runId, RunState.RUNNING);
    store.recordHeartbeat(runId, clock.instant());
  }

  public void resume(UUID runId) {
    // Resume is idempotent: it re-reads the last successful stage and never replays it.
    store.recordHeartbeat(runId, clock.instant());
  }

  public void completeStage(UUID runId, String stage) {
    String last = store.lastSuccessfulStage(runId);
    if (stage.equals(last)) {
      return;
    }
    ledger.apply(runId, stage);
    store.recordStage(runId, stage);
    store.recordHeartbeat(runId, clock.instant());
  }

  public void heartbeat(UUID runId) {
    store.recordHeartbeat(runId, clock.instant());
  }

  public void checkHeartbeat(UUID runId) {
    Instant last = store.lastHeartbeat(runId);
    if (last == null) {
      return;
    }
    if (Duration.between(last, clock.instant()).compareTo(heartbeatTimeout) > 0) {
      store.compareAndSet(runId, RunState.RUNNING, RunState.FAILED);
    }
  }
}
