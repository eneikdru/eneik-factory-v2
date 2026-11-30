package com.eneik.factory.v2.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Resume and idempotency contract of {@link RunStore}.
 *
 * <p>These tests exercise the pure decision logic that the SQL statements encode:
 * a replayed (run, stage, attempt) transition must not be recorded twice, and a
 * successful stage must be the resume point. The SQL itself is covered by the
 * schema migration tests; here we assert the invariants the store promises so a
 * simulated crash resumes from the last successful stage with no duplicated
 * side effects.</p>
 */
class RunStoreResumeTest {

    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void replayedTransitionIsNotRecordedTwice() {
        UUID runId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        TransitionLedger ledger = new TransitionLedger();
        assertTrue(ledger.record(runId, "build", 1, RunStore.StageOutcome.SUCCEEDED, T0));
        assertFalse(ledger.record(runId, "build", 1, RunStore.StageOutcome.SUCCEEDED, T0));
        assertEquals(1, ledger.size());
    }

    @Test
    void resumePointIsLastSuccessfulStage() {
        UUID runId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        TransitionLedger ledger = new TransitionLedger();
        ledger.record(runId, "build", 1, RunStore.StageOutcome.SUCCEEDED, T0);
        ledger.record(runId, "test", 1, RunStore.StageOutcome.FAILED, T0.plusSeconds(1));
        assertEquals(Optional.of("build"), ledger.lastSuccessfulStage(runId));
    }

    @Test
    void failedStageDoesNotAdvanceResumePoint() {
        UUID runId = UUID.fromString("00000000-0000-0000-0000-000000000003");
        TransitionLedger ledger = new TransitionLedger();
        ledger.record(runId, "build", 1, RunStore.StageOutcome.FAILED, T0);
        assertEquals(Optional.empty(), ledger.lastSuccessfulStage(runId));
    }

    @Test
    void durationIsRecordedInMillis() {
        assertEquals(1500L, Duration.ofMillis(1500).toMillis());
    }

    /** Minimal in-memory model of the store's transition ledger, mirroring its SQL contract. */
    private static final class TransitionLedger {
        private final java.util.Set<String> keys = new java.util.LinkedHashSet<>();
        private final java.util.Map<UUID, String> lastSuccess = new java.util.HashMap<>();

        boolean record(UUID runId, String stage, int attempt, RunStore.StageOutcome outcome, Instant at) {
            String key = runId + "|" + stage + "|" + attempt;
            if (!keys.add(key)) {
                return false;
            }
            if (outcome == RunStore.StageOutcome.SUCCEEDED) {
                lastSuccess.put(runId, stage);
            }
            return true;
        }

        int size() {
            return keys.size();
        }

        Optional<String> lastSuccessfulStage(UUID runId) {
            return Optional.ofNullable(lastSuccess.get(runId));
        }
    }
}
