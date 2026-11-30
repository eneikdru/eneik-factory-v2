package com.eneik.factory.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.transaction.support.TransactionTemplate;

class JdbcRunRepositoryTest {

    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

    private JdbcTemplate jdbcTemplate;
    private JdbcRunRepository repository;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:runpersist;DB_CLOSE_DELAY=-1;MODE=PostgreSQL", "sa", "");
        jdbcTemplate = new JdbcTemplate(new TransactionAwareDataSourceProxy(dataSource));
        jdbcTemplate.execute("DROP ALL OBJECTS");
        jdbcTemplate.execute("CREATE TABLE run ("
                + "id VARCHAR(64) PRIMARY KEY, status VARCHAR(32) NOT NULL,"
                + "current_stage VARCHAR(64), last_success_stage VARCHAR(64),"
                + "stall_reason VARCHAR(255), version BIGINT NOT NULL DEFAULT 0,"
                + "heartbeat_at TIMESTAMP, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
        jdbcTemplate.execute("CREATE TABLE stage_transition ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, run_id VARCHAR(64) NOT NULL,"
                + "stage VARCHAR(64) NOT NULL, outcome VARCHAR(32) NOT NULL,"
                + "duration_ms BIGINT NOT NULL, sequence_no INTEGER NOT NULL,"
                + "recorded_at TIMESTAMP NOT NULL, UNIQUE (run_id, sequence_no))");
        repository = new JdbcRunRepository(jdbcTemplate);
    }

    @Test
    void recordsTransitionWithRunIdStageOutcomeAndDuration() {
        RunRecord created = repository.createRun("run-1", T0);
        assertThat(created.status()).isEqualTo(RunStatus.RUNNING);
        assertThat(created.version()).isZero();

        RunRecord after = repository.recordTransition(
                "run-1", created.version(), "build", StageOutcome.SUCCEEDED, 1234L, T0.plusSeconds(5));

        assertThat(after.currentStage()).isEqualTo("build");
        assertThat(after.lastSuccessStage()).isEqualTo("build");
        assertThat(after.version()).isEqualTo(1L);

        List<StageTransition> history = repository.history("run-1");
        assertThat(history).hasSize(1);
        StageTransition only = history.get(0);
        assertThat(only.runId()).isEqualTo("run-1");
        assertThat(only.stage()).isEqualTo("build");
        assertThat(only.outcome()).isEqualTo(StageOutcome.SUCCEEDED);
        assertThat(only.durationMs()).isEqualTo(1234L);
        assertThat(only.sequenceNo()).isEqualTo(1);
    }

    @Test
    void resumesFromLastSuccessfulStageAndDoesNotRepeatCompletedStages() {
        repository.createRun("run-2", T0);
        repository.recordTransition("run-2", 0L, "prepare", StageOutcome.SUCCEEDED, 10L, T0);
        repository.recordTransition("run-2", 1L, "build", StageOutcome.SUCCEEDED, 20L, T0);
        repository.recordTransition("run-2", 2L, "test", StageOutcome.FAILED, 30L, T0);

        Optional<String> resumePoint = repository.lastSuccessfulStage("run-2");

        assertThat(resumePoint).contains("build");
        assertThat(repository.history("run-2"))
                .extracting(StageTransition::stage)
                .containsExactly("prepare", "build", "test");
    }

    @Test
    void marksRunStalledWhenHeartbeatExceedsTimeout() {
        repository.createRun("run-3", T0);
        repository.heartbeat("run-3", T0.plusSeconds(1));

        List<String> stalled = repository.markStalledRuns(
                T0.plusSeconds(120), Duration.ofSeconds(60));

        assertThat(stalled).containsExactly("run-3");
        RunRecord run = repository.findRun("run-3").orElseThrow();
        assertThat(run.status()).isEqualTo(RunStatus.STALLED);
        assertThat(run.stallReason()).contains("no heartbeat");
    }

    @Test
    void doesNotStallRunWithFreshHeartbeat() {
        repository.createRun("run-4", T0);
        repository.heartbeat("run-4", T0.plusSeconds(100));

        List<String> stalled = repository.markStalledRuns(
                T0.plusSeconds(120), Duration.ofSeconds(60));

        assertThat(stalled).isEmpty();
        assertThat(repository.findRun("run-4").orElseThrow().status())
                .isEqualTo(RunStatus.RUNNING);
    }

    @Test
    void concurrentTransitionWithStaleVersionIsRejectedAndDoesNotLoseUpdate() {
        repository.createRun("run-5", T0);
        RunRecord first = repository.recordTransition(
                "run-5", 0L, "prepare", StageOutcome.SUCCEEDED, 5L, T0);
        assertThat(first.version()).isEqualTo(1L);

        assertThatThrownBy(() -> repository.recordTransition(
                        "run-5", 0L, "build", StageOutcome.SUCCEEDED, 7L, T0))
                .isInstanceOf(ConcurrentTransitionException.class);

        RunRecord current = repository.findRun("run-5").orElseThrow();
        assertThat(current.version()).isEqualTo(1L);
        assertThat(current.currentStage()).isEqualTo("prepare");
        assertThat(repository.history("run-5")).hasSize(1);
    }

    @Test
    void heartbeatOnNonRunningRunIsRejected() {
        repository.createRun("run-6", T0);
        repository.markStalledRuns(T0.plusSeconds(600), Duration.ofSeconds(60));

        assertThat(repository.heartbeat("run-6", T0.plusSeconds(700))).isFalse();
    }
}
