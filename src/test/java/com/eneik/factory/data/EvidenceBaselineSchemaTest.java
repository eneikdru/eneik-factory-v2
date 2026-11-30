package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.evidence.AbArmOutcome;
import com.eneik.factory.evidence.DispatchAttempt;
import com.eneik.factory.evidence.EvidenceQuery;
import com.eneik.factory.evidence.EvidenceRepository;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the evidence baseline schema and repository.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so
 * the migration file itself is exercised, not a hand-written copy of it. All
 * timestamps are fixed constants, so the test is fully deterministic.</p>
 */
class EvidenceBaselineSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129223435304__create_evidence_baseline_tables.sql";
    private static final Instant T0 = Instant.parse("2026-11-29T22:00:00Z");
    private static final Instant T1 = Instant.parse("2026-11-29T22:05:00Z");
    private static final Instant T2 = Instant.parse("2026-11-29T22:10:00Z");
    private static final String CONFIG = "cfg-2026-11-29-a";

    private Connection connection;
    private EvidenceRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:evidence_baseline;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        String ddl = Files.readString(Path.of(MIGRATION), StandardCharsets.UTF_8);
        try (Statement st = connection.createStatement()) {
            for (String statement : ddl.split(";")) {
                String trimmed = statement.trim();
                if (!trimmed.isEmpty()) {
                    st.execute(trimmed);
                }
            }
        }
        repository = new EvidenceRepository(connection);
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement st = connection.createStatement()) {
            st.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void dispatchAttemptStoresWorkerDurationOutcomeAndConfigVersion() throws Exception {
        repository.openWindow(CONFIG, T0);
        repository.recordAttempt(new DispatchAttempt(
                "att-1", "task-1", "worker-7", CONFIG, 1, T0, T1, 300_000L,
                DispatchAttempt.Outcome.SUCCEEDED));

        DispatchAttempt stored = repository.findAttempt("att-1").orElseThrow();
        assertEquals("worker-7", stored.workerId());
        assertEquals(300_000L, stored.durationMillis());
        assertEquals(DispatchAttempt.Outcome.SUCCEEDED, stored.outcome());
        assertEquals(CONFIG, stored.configVersion());
    }

    @Test
    void shadowAbRunStoresBothArmsUnderOneCorrelationId() throws Exception {
        repository.openWindow(CONFIG, T0);
        repository.recordAttempt(new DispatchAttempt(
                "att-c", "task-9", "worker-a", CONFIG, 1, T0, T1, 60_000L,
                DispatchAttempt.Outcome.SUCCEEDED));
        repository.recordAttempt(new DispatchAttempt(
                "att-t", "task-9", "worker-b", CONFIG, 1, T0, T1, 90_000L,
                DispatchAttempt.Outcome.FAILED));

        repository.recordAbArm("corr-1", AbArmOutcome.Arm.CONTROL, "att-c", "input-ref-9",
                DispatchAttempt.Outcome.SUCCEEDED, T1);
        repository.recordAbArm("corr-1", AbArmOutcome.Arm.TREATMENT, "att-t", "input-ref-9",
                DispatchAttempt.Outcome.FAILED, T1);

        List<AbArmOutcome> arms = repository.findAbArms("corr-1");
        assertEquals(2, arms.size());
        assertEquals(AbArmOutcome.Arm.CONTROL, arms.get(0).arm());
        assertEquals(AbArmOutcome.Arm.TREATMENT, arms.get(1).arm());
        assertEquals(arms.get(0).correlationId(), arms.get(1).correlationId());
    }

    @Test
    void requeuedTaskLinksBothAttemptsToOneTaskIdentity() throws Exception {
        repository.openWindow(CONFIG, T0);
        repository.recordAttempt(new DispatchAttempt(
                "att-r1", "task-r", "worker-x", CONFIG, 1, T0, T1, 10_000L,
                DispatchAttempt.Outcome.REQUEUED));
        repository.recordAttempt(new DispatchAttempt(
                "att-r2", "task-r", "worker-y", CONFIG, 2, T1, T2, 20_000L,
                DispatchAttempt.Outcome.SUCCEEDED));

        List<DispatchAttempt> attempts = repository.findAttemptsForTask("task-r");
        assertEquals(2, attempts.size());
        assertEquals("att-r1", attempts.get(0).attemptId());
        assertEquals("att-r2", attempts.get(1).attemptId());
        assertEquals(attempts.get(0).taskIdentity(), attempts.get(1).taskIdentity());
    }

    @Test
    void calibrationQueryReturnsOnlyCompleteConfigurationWindows() throws Exception {
        repository.openWindow(CONFIG, T0);
        repository.recordAttempt(new DispatchAttempt(
                "att-open", "task-o", "worker-1", CONFIG, 1, T0, T1, 1_000L,
                DispatchAttempt.Outcome.SUCCEEDED));

        assertTrue(repository.findCompleteWindowDispatches(CONFIG).isEmpty(),
                "an open window must not be usable as calibration evidence");

        assertTrue(repository.closeWindow(CONFIG, T2));
        assertFalse(repository.closeWindow(CONFIG, T2), "closing twice must be a no-op");

        List<DispatchAttempt> evidence = repository.findCompleteWindowDispatches(CONFIG);
        assertEquals(1, evidence.size());
        assertEquals("att-open", evidence.get(0).attemptId());
        assertTrue(EvidenceQuery.isCompleteWindow(
                new EvidenceQuery.ConfigurationWindow(CONFIG, T0, T2)));
    }

    @Test
    void finishAttemptIsAtomicallyGuardedAgainstConcurrentTransition() throws Exception {
        repository.openWindow(CONFIG, T0);
        repository.recordAttempt(new DispatchAttempt(
                "att-g", "task-g", "worker-1", CONFIG, 1, T0, null, null,
                DispatchAttempt.Outcome.REQUEUED));

        assertTrue(repository.finishAttempt("att-g", DispatchAttempt.Outcome.REQUEUED,
                DispatchAttempt.Outcome.SUCCEEDED, T1, 5_000L));
        assertFalse(repository.finishAttempt("att-g", DispatchAttempt.Outcome.REQUEUED,
                DispatchAttempt.Outcome.FAILED, T2, 9_000L),
                "a second transition from the same expected state must not apply");

        DispatchAttempt stored = repository.findAttempt("att-g").orElseThrow();
        assertEquals(DispatchAttempt.Outcome.SUCCEEDED, stored.outcome());
        assertNotNull(stored.finishedAt());
    }

    @Test
    void recordingTheSameAttemptTwiceIsIdempotent() throws Exception {
        repository.openWindow(CONFIG, T0);
        DispatchAttempt attempt = new DispatchAttempt(
                "att-i", "task-i", "worker-1", CONFIG, 1, T0, T1, 1_000L,
                DispatchAttempt.Outcome.SUCCEEDED);
        repository.recordAttempt(attempt);
        repository.recordAttempt(attempt);

        assertEquals(1, repository.findAttemptsForTask("task-i").size());
    }

    @Test
    void abArmOutcomeRejectsRequeuedOutcome() {
        assertThrows(IllegalArgumentException.class, () -> new AbArmOutcome(
                "corr-x", AbArmOutcome.Arm.CONTROL, "att-x", DispatchAttempt.Outcome.REQUEUED));
    }
}
