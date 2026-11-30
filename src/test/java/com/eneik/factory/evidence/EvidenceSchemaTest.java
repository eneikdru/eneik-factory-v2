package com.eneik.factory.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class EvidenceSchemaTest {

    private static final Instant T0 = Instant.parse("2026-11-29T22:34:35Z");

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() {
        DispatchAttempt attempt = new DispatchAttempt(
                "att-1", "task-1", "worker-7", "cfg-2026-11-29", 1,
                T0, T0.plusSeconds(3), 3000L, DispatchAttempt.Outcome.SUCCEEDED);

        assertEquals("worker-7", attempt.workerId());
        assertEquals(3000L, attempt.durationMillis());
        assertEquals(DispatchAttempt.Outcome.SUCCEEDED, attempt.outcome());
        assertEquals("cfg-2026-11-29", attempt.configVersion());
    }

    @Test
    void requeuedAttemptsShareOneTaskIdentity() {
        DispatchAttempt first = new DispatchAttempt(
                "att-1", "task-1", "worker-7", "cfg-2026-11-29", 1,
                T0, T0.plusSeconds(1), 1000L, DispatchAttempt.Outcome.REQUEUED);
        DispatchAttempt second = new DispatchAttempt(
                "att-2", "task-1", "worker-9", "cfg-2026-11-29", 2,
                T0.plusSeconds(2), T0.plusSeconds(5), 3000L, DispatchAttempt.Outcome.SUCCEEDED);

        assertEquals(first.taskIdentity(), second.taskIdentity());
        assertEquals(1, first.attemptNo());
        assertEquals(2, second.attemptNo());
    }

    @Test
    void abArmsShareCorrelationIdAndRejectRequeuedOutcome() {
        AbArmOutcome control = new AbArmOutcome(
                "corr-1", AbArmOutcome.Arm.CONTROL, "att-1", DispatchAttempt.Outcome.SUCCEEDED);
        AbArmOutcome treatment = new AbArmOutcome(
                "corr-1", AbArmOutcome.Arm.TREATMENT, "att-2", DispatchAttempt.Outcome.FAILED);

        assertEquals(control.correlationId(), treatment.correlationId());
        assertThrows(IllegalArgumentException.class, () -> new AbArmOutcome(
                "corr-1", AbArmOutcome.Arm.CONTROL, "att-3", DispatchAttempt.Outcome.REQUEUED));
    }

    @Test
    void calibrationOnlyReadsCompleteConfigurationWindows() {
        EvidenceQuery.ConfigurationWindow open = new EvidenceQuery.ConfigurationWindow(
                "cfg-open", T0, null);
        EvidenceQuery.ConfigurationWindow closed = new EvidenceQuery.ConfigurationWindow(
                "cfg-closed", T0, T0.plusSeconds(60));

        assertFalse(EvidenceQuery.isCompleteWindow(open));
        assertTrue(EvidenceQuery.isCompleteWindow(closed));
        assertTrue(EvidenceQuery.COMPLETE_WINDOW_DISPATCHES.contains("w.closed_at IS NOT NULL"));
    }

    @Test
    void dispatchAttemptRejectsInvalidDurationsAndOrdering() {
        assertThrows(IllegalArgumentException.class, () -> new DispatchAttempt(
                "att-1", "task-1", "worker-7", "cfg", 1,
                T0, T0, -1L, DispatchAttempt.Outcome.FAILED));
        assertThrows(IllegalArgumentException.class, () -> new DispatchAttempt(
                "att-1", "task-1", "worker-7", "cfg", 0,
                T0, T0, 0L, DispatchAttempt.Outcome.FAILED));
        assertThrows(IllegalArgumentException.class, () -> new DispatchAttempt(
                "att-1", "task-1", "worker-7", "cfg", 1,
                T0, T0.minusSeconds(1), 0L, DispatchAttempt.Outcome.FAILED));
    }
}
