package com.eneik.factory.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.eneik.factory.retrieval.RetrievalTelemetryRepository;
import com.eneik.factory.retrieval.RetrievalTelemetryRepository.RetrievalSelection;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

class RetrievalAuditSchemaTest {

    private static final Instant T0 = Instant.parse("2026-11-29T22:34:29Z");

    private DataSource dataSource;
    private RetrievalTelemetryRepository repository;

    @BeforeEach
    void setUp() {
        dataSource = new EmbeddedDatabaseBuilder()
                .setType(EmbeddedDatabaseType.H2)
                .setName("retrieval-audit-" + System.nanoTime())
                .addScript("classpath:db/migration/V20261129223429786__create_retrieval_audit_schema.sql")
                .build();
        repository = new RetrievalTelemetryRepository(dataSource);
    }

    @Test
    void storesSelectionsWithWeightsAndTieBreak() {
        repository.beginRun("run-1", "fp-1", "weight-desc-then-slot-asc", T0);
        repository.recordSelection(sel("run-1", "SLOT-03", "5.000", 0));
        repository.recordSelection(sel("run-1", "SLOT-07", "2.500", 1));
        assertThat(repository.finalizeRun("run-1", null)).isTrue();

        List<RetrievalSelection> stored = repository.selectionsForRun("run-1");
        assertThat(stored).hasSize(2);
        assertThat(stored.get(0).slotId()).isEqualTo("SLOT-03");
        assertThat(stored.get(0).effectiveWeight()).isEqualByComparingTo(new BigDecimal("5.000"));
        assertThat(stored.get(1).slotId()).isEqualTo("SLOT-07");

        String tieBreak = new JdbcTemplate(dataSource).queryForObject(
                "SELECT tie_break FROM retrieval_run WHERE run_id = ?", String.class, "run-1");
        assertThat(tieBreak).isEqualTo("weight-desc-then-slot-asc");
    }

    @Test
    void failedSlotLoadMarksRunDegradedNotFailed() {
        repository.beginRun("run-2", "fp-2", "weight-desc", T0);
        repository.recordSelection(new RetrievalSelection(
                "run-2", "SLOT-11", BigDecimal.ZERO, 0, true, "slot load timeout", T0));
        assertThat(repository.finalizeRun("run-2", "SLOT-11")).isTrue();

        String status = new JdbcTemplate(dataSource).queryForObject(
                "SELECT status FROM retrieval_run WHERE run_id = ?", String.class, "run-2");
        assertThat(status).isEqualTo("DEGRADED");
    }

    @Test
    void finalizeIsAtomicallyGuarded() {
        repository.beginRun("run-3", "fp-3", "weight-desc", T0);
        assertThat(repository.finalizeRun("run-3", null)).isTrue();
        assertThat(repository.finalizeRun("run-3", null)).isFalse();
    }

    @Test
    void selectionsReturnedInWeightOrder() {
        repository.beginRun("run-4", "fp-4", "weight-desc", T0);
        repository.recordSelection(sel("run-4", "SLOT-01", "1.000", 2));
        repository.recordSelection(sel("run-4", "SLOT-02", "8.000", 0));
        repository.recordSelection(sel("run-4", "SLOT-05", "4.000", 1));

        List<RetrievalSelection> stored = repository.selectionsForRun("run-4");
        assertThat(stored).extracting(RetrievalSelection::slotId)
                .containsExactly("SLOT-02", "SLOT-05", "SLOT-01");
    }

    @Test
    void purgeRemovesOldRunsWithoutBreakingNewerRuns() {
        repository.beginRun("old-run", "fp-old", "weight-desc", T0.minusSeconds(86_400));
        repository.recordSelection(sel("old-run", "SLOT-01", "1.000", 0));
        repository.beginRun("new-run", "fp-new", "weight-desc", T0);
        repository.recordSelection(sel("new-run", "SLOT-02", "5.000", 0));

        int purged = repository.purgeRunsOlderThan(T0.minusSeconds(3_600));

        assertThat(purged).isEqualTo(1);
        assertThat(repository.selectionsForRun("old-run")).isEmpty();
        assertThat(repository.selectionsForRun("new-run")).hasSize(1);
    }

    @Test
    void failedSelectionRequiresReason() {
        assertThatThrownBy(() -> new RetrievalSelection(
                "run-x", "SLOT-01", BigDecimal.ONE, 0, true, null, T0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static RetrievalSelection sel(String runId, String slotId, String weight, int rank) {
        return new RetrievalSelection(
                runId, slotId, new BigDecimal(weight), rank, false, null, T0);
    }
}
