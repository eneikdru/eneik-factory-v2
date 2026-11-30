package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Executable specification of the measurement storage contract described in
 * {@code docs/data/measurement-schema.md}.
 *
 * <p>The contract is modelled in memory so that the invariants the eventual physical migration
 * must satisfy are pinned down and verified now, without introducing a datasource this slice does
 * not own. Every check here corresponds to one acceptance criterion of the slice.
 */
class MeasurementSchemaContractTest {

    private static final String CONFIG_V1 = "cfg-v1";

    /** Minimal in-memory model of {@code config_window}. */
    private static final class ConfigWindow {
        final String configVersion;
        final long openedAt;
        Long closedAt;

        ConfigWindow(String configVersion, long openedAt) {
            this.configVersion = Objects.requireNonNull(configVersion, "configVersion");
            this.openedAt = openedAt;
        }

        void close(long at) {
            if (at < openedAt) {
                throw new IllegalArgumentException("window cannot close before it opens");
            }
            this.closedAt = at;
        }

        boolean isComplete() {
            return closedAt != null;
        }

        boolean contains(long start, long finish) {
            return isComplete() && start >= openedAt && finish <= closedAt;
        }
    }

    /** Minimal in-memory model of {@code dispatch_attempt}. */
    private static final class DispatchAttempt {
        final UUID attemptId = UUID.randomUUID();
        final UUID taskId;
        final int attemptNo;
        final String workerId;
        final String configVersion;
        final long startedAt;
        final UUID correlationId;
        final String arm;
        Long finishedAt;
        Long durationMs;
        String outcome;

        DispatchAttempt(
                UUID taskId,
                int attemptNo,
                String workerId,
                String configVersion,
                long startedAt,
                UUID correlationId,
                String arm) {
            if (attemptNo < 1) {
                throw new IllegalArgumentException("attempt_no must be >= 1");
            }
            if (arm != null && !arm.equals("control") && !arm.equals("treatment")) {
                throw new IllegalArgumentException("arm must be control, treatment or null");
            }
            this.taskId = Objects.requireNonNull(taskId, "taskId");
            this.attemptNo = attemptNo;
            this.workerId = Objects.requireNonNull(workerId, "workerId");
            this.configVersion = Objects.requireNonNull(configVersion, "configVersion");
            this.startedAt = startedAt;
            this.correlationId = Objects.requireNonNull(correlationId, "correlationId");
            this.arm = arm;
        }

        void finish(long at, String result) {
            if (at < startedAt) {
                throw new IllegalArgumentException("finished_at must not precede started_at");
            }
            if (!result.equals("completed") && !result.equals("failed") && !result.equals("abandoned")) {
                throw new IllegalArgumentException("unknown outcome: " + result);
            }
            this.finishedAt = at;
            this.durationMs = at - startedAt;
            this.outcome = result;
        }

        boolean isTerminal() {
            return finishedAt != null && durationMs != null && outcome != null;
        }

        boolean isRunning() {
            return finishedAt == null && durationMs == null && outcome == null;
        }
    }

    /** Minimal in-memory model of {@code task_identity}. */
    private static final class TaskIdentity {
        final UUID taskId = UUID.randomUUID();
        final String inputRef;

        TaskIdentity(String inputRef) {
            this.inputRef = Objects.requireNonNull(inputRef, "inputRef");
        }
    }

    /** Enforces {@code UNIQUE (task_id, attempt_no)}. */
    private static final class AttemptStore {
        private final Map<String, DispatchAttempt> byTaskAndAttempt = new HashMap<>();
        private final List<DispatchAttempt> all = new ArrayList<>();

        void insert(DispatchAttempt attempt) {
            String key = attempt.taskId + "#" + attempt.attemptNo;
            if (byTaskAndAttempt.containsKey(key)) {
                throw new IllegalStateException("duplicate (task_id, attempt_no): " + key);
            }
            byTaskAndAttempt.put(key, attempt);
            all.add(attempt);
        }

        List<DispatchAttempt> attemptsFor(UUID taskId) {
            List<DispatchAttempt> result = new ArrayList<>();
            for (DispatchAttempt attempt : all) {
                if (attempt.taskId.equals(taskId)) {
                    result.add(attempt);
                }
            }
            return result;
        }

        List<DispatchAttempt> calibrationEvidence(Map<String, ConfigWindow> windows) {
            List<DispatchAttempt> result = new ArrayList<>();
            for (DispatchAttempt attempt : all) {
                if (!attempt.isTerminal()) {
                    continue;
                }
                ConfigWindow window = windows.get(attempt.configVersion);
                if (window != null && window.contains(attempt.startedAt, attempt.finishedAt)) {
                    result.add(attempt);
                }
            }
            return result;
        }
    }

    @Test
    void dispatchRecordStoresWorkerDurationOutcomeAndConfigVersion() {
        TaskIdentity task = new TaskIdentity("sha256:input-a");
        DispatchAttempt attempt =
                new DispatchAttempt(task.taskId, 1, "worker-7", CONFIG_V1, 1_000L, UUID.randomUUID(), null);

        assertTrue(attempt.isRunning(), "a freshly started attempt must be fully running");
        attempt.finish(1_750L, "completed");

        assertTrue(attempt.isTerminal(), "a finished attempt must be fully terminal");
        assertEquals("worker-7", attempt.workerId);
        assertEquals(Long.valueOf(750L), attempt.durationMs);
        assertEquals("completed", attempt.outcome);
        assertEquals(CONFIG_V1, attempt.configVersion);
    }

    @Test
    void shadowAbArmsShareCorrelationIdAndInputReference() {
        TaskIdentity task = new TaskIdentity("sha256:input-b");
        UUID correlationId = UUID.randomUUID();

        DispatchAttempt control =
                new DispatchAttempt(task.taskId, 1, "worker-a", CONFIG_V1, 2_000L, correlationId, "control");
        DispatchAttempt treatment =
                new DispatchAttempt(task.taskId, 2, "worker-b", CONFIG_V1, 2_000L, correlationId, "treatment");
        control.finish(2_400L, "completed");
        treatment.finish(2_900L, "failed");

        assertEquals(control.correlationId, treatment.correlationId);
        assertEquals(control.taskId, treatment.taskId);
        assertEquals("sha256:input-b", task.inputRef);
        assertTrue(control.isTerminal() && treatment.isTerminal());
    }

    @Test
    void requeuedTaskLinksBothAttemptsToOneTaskIdentity() {
        TaskIdentity task = new TaskIdentity("sha256:input-c");
        AttemptStore store = new AttemptStore();

        DispatchAttempt first =
                new DispatchAttempt(task.taskId, 1, "worker-a", CONFIG_V1, 3_000L, UUID.randomUUID(), null);
        first.finish(3_100L, "failed");
        store.insert(first);

        DispatchAttempt second =
                new DispatchAttempt(task.taskId, 2, "worker-b", CONFIG_V1, 3_200L, UUID.randomUUID(), null);
        second.finish(3_500L, "completed");
        store.insert(second);

        List<DispatchAttempt> attempts = store.attemptsFor(task.taskId);
        assertEquals(2, attempts.size());
        assertEquals(1, attempts.get(0).attemptNo);
        assertEquals(2, attempts.get(1).attemptNo);
        assertEquals("worker-a", attempts.get(0).workerId);
        assertEquals("worker-b", attempts.get(1).workerId);

        DispatchAttempt duplicate =
                new DispatchAttempt(task.taskId, 2, "worker-c", CONFIG_V1, 3_600L, UUID.randomUUID(), null);
        assertThrows(IllegalStateException.class, () -> store.insert(duplicate));
    }

    @Test
    void calibrationReturnsOnlyRecordsFromCompleteConfigurationWindows() {
        Map<String, ConfigWindow> windows = new HashMap<>();
        ConfigWindow complete = new ConfigWindow(CONFIG_V1, 1_000L);
        complete.close(5_000L);
        windows.put(CONFIG_V1, complete);

        ConfigWindow open = new ConfigWindow("cfg-v2", 6_000L);
        windows.put("cfg-v2", open);

        AttemptStore store = new AttemptStore();
        TaskIdentity task = new TaskIdentity("sha256:input-d");

        DispatchAttempt inside =
                new DispatchAttempt(task.taskId, 1, "worker-a", CONFIG_V1, 2_000L, UUID.randomUUID(), null);
        inside.finish(2_500L, "completed");
        store.insert(inside);

        DispatchAttempt inOpenWindow =
                new DispatchAttempt(task.taskId, 2, "worker-b", "cfg-v2", 6_100L, UUID.randomUUID(), null);
        inOpenWindow.finish(6_400L, "completed");
        store.insert(inOpenWindow);

        DispatchAttempt stillRunning =
                new DispatchAttempt(task.taskId, 3, "worker-c", CONFIG_V1, 3_000L, UUID.randomUUID(), null);
        store.insert(stillRunning);

        List<DispatchAttempt> evidence = store.calibrationEvidence(windows);

        assertEquals(1, evidence.size(), "only the attempt inside a complete window is evidence");
        assertEquals(inside.attemptId, evidence.get(0).attemptId);
        assertFalse(open.isComplete(), "an unclosed window is never calibration evidence");
        assertTrue(complete.isComplete());
    }

    @Test
    void terminalFieldsAreWrittenTogetherAndOrderingIsEnforced() {
        TaskIdentity task = new TaskIdentity("sha256:input-e");
        DispatchAttempt attempt =
                new DispatchAttempt(task.taskId, 1, "worker-a", CONFIG_V1, 4_000L, UUID.randomUUID(), null);

        assertThrows(IllegalArgumentException.class, () -> attempt.finish(3_999L, "completed"));
        assertThrows(IllegalArgumentException.class, () -> attempt.finish(4_100L, "unknown"));
        assertTrue(attempt.isRunning(), "a rejected finish must leave the row untouched");

        attempt.finish(4_100L, "abandoned");
        assertTrue(attempt.isTerminal());
        assertEquals(Long.valueOf(100L), attempt.durationMs);
    }
}
