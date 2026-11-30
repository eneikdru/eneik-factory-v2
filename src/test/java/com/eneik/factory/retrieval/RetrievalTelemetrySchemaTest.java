package com.eneik.factory.retrieval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema tests for the retrieval telemetry migration.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so
 * the migration's constraints and ordering behavior are exercised without an
 * external database. The migration file is applied verbatim.
 */
class RetrievalTelemetrySchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:retrieval_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "sa",
                "");
        applyMigration();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (connection != null) {
            connection.close();
        }
    }

    private void applyMigration() throws Exception {
        String sql = new String(
                java.nio.file.Files.readAllBytes(java.nio.file.Path.of(
                        "src/main/resources/db/migration/V20261129223429786__create_retrieval_telemetry.sql")),
                java.nio.charset.StandardCharsets.UTF_8);
        try (Statement st = connection.createStatement()) {
            for (String statement : sql.split(";")) {
                String trimmed = statement.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("--")) {
                    st.execute(trimmed);
                }
            }
        }
    }

    private void insertRun(UUID runId, String status, boolean degraded, String failedSlotId)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_run (run_id, status, degraded, failed_slot_id) VALUES (?, ?, ?, ?)")) {
            ps.setObject(1, runId);
            ps.setString(2, status);
            ps.setBoolean(3, degraded);
            ps.setString(4, failedSlotId);
            ps.executeUpdate();
        }
    }

    private void insertSelection(UUID runId, String slotId, String weight, String tieBreak)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO retrieval_selection (run_id, slot_id, effective_weight, tie_break) "
                        + "VALUES (?, ?, ?, ?)")) {
            ps.setObject(1, runId);
            ps.setString(2, slotId);
            ps.setBigDecimal(3, new BigDecimal(weight));
            ps.setString(4, tieBreak);
            ps.executeUpdate();
        }
    }

    @Test
    void storesSelectedSlotsWithWeightsAndTieBreak() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "COMPLETED", false, null);
        insertSelection(runId, "SLOT-03", "5.000", "higher_effective_weight");
        insertSelection(runId, "SLOT-07", "2.500", "higher_effective_weight");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_id, effective_weight, tie_break FROM retrieval_selection "
                        + "WHERE run_id = ? ORDER BY effective_weight DESC, slot_id")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                List<String> slots = new ArrayList<>();
                List<BigDecimal> weights = new ArrayList<>();
                List<String> tieBreaks = new ArrayList<>();
                while (rs.next()) {
                    slots.add(rs.getString("slot_id"));
                    weights.add(rs.getBigDecimal("effective_weight"));
                    tieBreaks.add(rs.getString("tie_break"));
                }
                assertThat(slots).containsExactly("SLOT-03", "SLOT-07");
                assertThat(weights).containsExactly(new BigDecimal("5.000"), new BigDecimal("2.500"));
                assertThat(tieBreaks).containsOnly("higher_effective_weight");
            }
        }
    }

    @Test
    void degradedRunRecordsFailedSlotId() throws Exception {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "DEGRADED", true, "SLOT-11");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT status, degraded, failed_slot_id FROM retrieval_run WHERE run_id = ?")) {
            ps.setObject(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("status")).isEqualTo("DEGRADED");
                assertThat(rs.getBoolean("degraded")).isTrue();
                assertThat(rs.getString("failed_slot_id")).isEqualTo("SLOT-11");
            }
        }
    }

    @Test
    void degradedStatusRequiresFailedSlotId() {
        assertThatThrownBy(() -> insertRun(UUID.randomUUID(), "DEGRADED", true, null))
                .isInstanceOf(SQLException.class);
    }

    @Test
    void retentionPurgeCascadesWithoutBreakingNewerRuns() throws Exception {
        UUID oldRun = UUID.randomUUID();
        UUID newRun = UUID.randomUUID();
        insertRun(oldRun, "COMPLETED", false, null);
        insertSelection(oldRun, "SLOT-01", "1.000", "higher_effective_weight");
        insertRun(newRun, "COMPLETED", false, null);
        insertSelection(newRun, "SLOT-02", "5.000", "higher_effective_weight");

        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM retrieval_run WHERE run_id = ?")) {
            ps.setObject(1, oldRun);
            ps.executeUpdate();
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = ?")) {
            ps.setObject(1, oldRun);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(1)).isZero();
            }
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM retrieval_selection WHERE run_id = ?")) {
            ps.setObject(1, newRun);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(1)).isEqualTo(1);
            }
        }
    }

    @Test
    void selectionRequiresExistingRun() {
        assertThatThrownBy(() -> insertSelection(UUID.randomUUID(), "SLOT-01", "1.000", "x"))
                .isInstanceOf(SQLException.class);
    }
}
