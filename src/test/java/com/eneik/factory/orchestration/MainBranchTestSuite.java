package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.factory.registry.CodedEntity;
import com.eneik.factory.registry.CodedEntityRegistry;
import com.eneik.factory.registry.EntityResolution;
import com.eneik.factory.registry.Tier;
import com.eneik.factory.weight.EffectiveWeightCalculator;
import com.eneik.factory.weight.WeightValidationException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Falsification harness for the main branch.
 *
 * <p>Each test names the exact behaviour it tries to falsify. A regression of
 * the same class fails here, loudly, before it can reach main.</p>
 */
class MainBranchTestSuite {

    private static final String EVIDENCE_MIGRATION =
            "db/migration/V20261129223435304__evidence_pool_dispatch_and_ab_outcome.sql";

    // ------------------------------------------------------------------
    // Orchestration state machine
    // ------------------------------------------------------------------

    @Test
    void runCannotCompleteFromPending() {
        OrchestrationRun run = new OrchestrationRun("run-pending");
        IllegalTransitionException ex = assertThrows(IllegalTransitionException.class, run::complete);
        assertEquals("run", ex.getEntity());
        assertEquals("PENDING", ex.getFrom());
        assertEquals("COMPLETED", ex.getTo());
        assertEquals(RunStatus.PENDING, run.getStatus());
    }

    @Test
    void completedRunIsTerminal() {
        OrchestrationRun run = new OrchestrationRun("run-terminal");
        run.start();
        run.complete();
        assertThrows(IllegalTransitionException.class, () -> run.fail("late"));
        assertEquals(RunStatus.COMPLETED, run.getStatus());
    }

    @Test
    void stageCannotRecordAttemptWhilePending() {
        StageExecution stage = new StageExecution("stage-pending", "build", 2);
        IllegalTransitionException ex = assertThrows(IllegalTransitionException.class, () ->
                stage.recordAttempt(new StageAttempt("a1", 1, AttemptOutcome.SUCCEEDED, null,
                        Instant.EPOCH)));
        assertEquals("stage", ex.getEntity());
        assertEquals(StageStatus.PENDING, stage.getStatus());
        assertTrue(stage.getAttempts().isEmpty());
    }

    @Test
    void stageRunnerRetriesUntilSuccessWithinBudget() {
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        AtomicInteger ids = new AtomicInteger();
        StageRunner runner = new StageRunner(clock, () -> "id-" + ids.incrementAndGet());
        StageExecution stage = new StageExecution("stage-retry", "build", 3);
        AtomicInteger calls = new AtomicInteger();

        boolean ok = runner.run(stage, () -> calls.incrementAndGet() >= 2);

        assertTrue(ok, "stage must succeed once the action returns true within budget");
        assertEquals(2, calls.get(), "action must be retried exactly until success");
        assertEquals(StageStatus.SUCCEEDED, stage.getStatus());
        assertEquals(2, stage.getAttempts().size());
    }

    @Test
    void stageRunnerFailsWhenBudgetExhausted() {
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        AtomicInteger ids = new AtomicInteger();
        StageRunner runner = new StageRunner(clock, () -> "id-" + ids.incrementAndGet());
        StageExecution stage = new StageExecution("stage-exhaust", "build", 2);

        boolean ok = runner.run(stage, () -> false);

        assertFalse(ok, "stage must report failure when the retry budget is exhausted");
        assertEquals(StageStatus.FAILED, stage.getStatus());
        assertEquals(2, stage.getAttempts().size());
    }

    // ------------------------------------------------------------------
    // Effective weight calculator
    // ------------------------------------------------------------------

    @Test
    void effectiveWeightNeverExceedsTierCeiling() {
        EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();
        assertEquals(8.0d, calculator.compute(com.eneik.factory.weight.Tier.T3, 10.0d), 0.0d);
        assertEquals(1.5d, calculator.compute(com.eneik.factory.weight.Tier.T1, 1.0e9d), 0.0d);
        assertEquals(4.0d, calculator.compute(com.eneik.factory.weight.Tier.T2, 100.0d), 0.0d);
    }

    @Test
    void effectiveWeightRejectsInvalidMultiplier() {
        EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();
        WeightValidationException negative = assertThrows(WeightValidationException.class,
                () -> calculator.compute(com.eneik.factory.weight.Tier.T3, -1.0d));
        assertEquals("multiplier", negative.field());
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(com.eneik.factory.weight.Tier.T3, Double.NaN));
        assertThrows(WeightValidationException.class,
                () -> calculator.compute(com.eneik.factory.weight.Tier.T3, null));
    }

    @Test
    void effectiveWeightIsBitIdenticalAcrossRepeatedCalls() {
        EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();
        double first = calculator.compute(com.eneik.factory.weight.Tier.T2, 1.3d);
        double second = calculator.compute(com.eneik.factory.weight.Tier.T2, 1.3d);
        assertEquals(Double.doubleToLongBits(first), Double.doubleToLongBits(second));
    }

    // ------------------------------------------------------------------
    // Coded entity registry
    // ------------------------------------------------------------------

    @Test
    void registryResolvesKnownCodedId() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        EntityResolution resolution = registry.resolve("ENT-042");
        assertTrue(resolution.isFound());
        CodedEntity entity = resolution.entity().orElseThrow();
        assertEquals("ENT-042", entity.entityId());
        assertEquals("SLOT-02", entity.slotId());
        assertEquals(Tier.T2, entity.tier());
    }

    @Test
    void registryReturnsNotFoundForUnknownIds() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        assertFalse(registry.resolve("ENT-999").isFound());
        assertFalse(registry.resolve("not-a-coded-id").isFound());
        assertFalse(registry.resolve(null).isFound());
    }

    @Test
    void registryEnumeratesExactlyEnt001ThroughEnt086() {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        Set<String> expected = new TreeSet<>();
        for (int i = 1; i <= 86; i++) {
            expected.add(String.format("ENT-%03d", i));
        }
        assertEquals(expected, registry.entityIds());
        assertEquals(86, registry.entityIds().size());
    }

    @Test
    void registryConcurrentReadsAreIdentical() throws Exception {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<CodedEntity>> tasks = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                tasks.add(() -> registry.resolve("ENT-042").entity().orElseThrow());
            }
            List<Future<CodedEntity>> futures = pool.invokeAll(tasks);
            CodedEntity first = futures.get(0).get();
            for (Future<CodedEntity> future : futures) {
                assertEquals(first, future.get());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------------------------
    // Evidence schema migration
    // ------------------------------------------------------------------

    @Test
    void evidenceMigrationDefinesRequiredColumns() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE pool_dispatch_evidence"),
                "pool_dispatch_evidence table must be defined");
        assertTrue(sql.contains("worker_id"), "worker id column required");
        assertTrue(sql.contains("duration_ms"), "duration column required");
        assertTrue(sql.contains("outcome"), "outcome column required");
        assertTrue(sql.contains("configuration_version"), "configuration version column required");
        assertTrue(sql.contains("task_identity"), "task identity column required for requeue linkage");
    }

    @Test
    void evidenceMigrationDefinesAbOutcomeCorrelation() throws IOException {
        String sql = readMigration();
        assertTrue(sql.contains("CREATE TABLE ab_run_outcome"),
                "ab_run_outcome table must be defined");
        assertTrue(sql.contains("correlation_id"), "correlation id column required");
        assertTrue(sql.contains("task_input_ref"), "task input reference column required");
        assertTrue(sql.contains("UNIQUE (correlation_id, arm)"),
                "both A/B arms must be uniquely keyed under one correlation id");
    }

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(EVIDENCE_MIGRATION)) {
            assertNotNull(in, "Migration resource must exist on the classpath: " + EVIDENCE_MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
