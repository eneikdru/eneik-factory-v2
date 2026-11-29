package com.eneik.generated.entity;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RetrievalAuditSchemaTest {

    private static final String URL = "jdbc:h2:mem:retrieval_audit;DB_CLOSE_DELAY=-1";

    @Test
    void schemaMigratesAndSupportsRetrievalAuditWorkflow() throws Exception {
        Flyway flyway = Flyway.configure().dataSource(URL, "sa", "").load();
        flyway.migrate();

        try (Connection c = DriverManager.getConnection(URL, "sa", "")) {
            assertThat(countRows(c, "retrieval_runs")).isZero();
            assertThat(countRows(c, "retrieval_selections")).isZero();

            long completedRunId = insertRun(c, "run-1", "COMPLETED", "weight-desc", null);
            insertSelection(c, completedRunId, "SLOT-03", new BigDecimal("8.0000"), 1);
            insertSelection(c, completedRunId, "SLOT-07", new BigDecimal("5.0000"), 2);
            insertSelection(c, completedRunId, "SLOT-01", new BigDecimal("1.5000"), 3);

            List<String> slots = querySlotsForRun(c, "run-1");
            assertThat(slots).containsExactly("SLOT-03", "SLOT-07", "SLOT-01");

            long degradedRunId = insertRun(c, "run-degraded", "DEGRADED", "none", "SLOT-11");
            assertThat(queryStatus(c, "run-degraded")).isEqualTo("DEGRADED");
            assertThat(queryFailedSlot(c, "run-degraded")).isEqualTo("SLOT-11");

            Timestamp oldTimestamp = Timestamp.valueOf(LocalDateTime.now().minusDays(31));
            long oldRunId = insertRunWithTimestamp(c, "run-old", "COMPLETED", "none", null, oldTimestamp);
            insertSelection(c, oldRunId, "SLOT-02", new BigDecimal("1.0000"), 1);

            int purged = purgeRunsOlderThanDays(c, 30);
            assertThat(purged).isGreaterThanOrEqualTo(1);
            assertThat(countSelectionsForInternalRun(c, oldRunId)).isZero();
            assertThat(countRunsByExternalId(c, "run-1")).isEqualTo(1);
            assertThat(countRunsByExternalId(c, "run-old")).isZero();
        }
    }

    private long insertRun(Connection c, String runId, String status, String tieBreak, String failedSlotId) throws SQLException {
        String sql = "INSERT INTO retrieval_runs(run_id, status, tie_break, failed_slot_id) VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, runId);
            ps.setString(2, status);
            ps.setString(3, tieBreak);
            ps.setString(4, failedSlotId);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                keys.next();
                return keys.getLong(1);
            }
        }
    }

    private long insertRunWithTimestamp(Connection c, String runId, String status, String tieBreak, String failedSlotId, Timestamp createdAt) throws SQLException {
        String sql = "INSERT INTO retrieval_runs(run_id, status, tie_break, failed_slot_id, created_at) VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, runId);
            ps.setString(2, status);
            ps.setString(3, tieBreak);
            ps.setString(4, failedSlotId);
            ps.setTimestamp(5, createdAt);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                keys.next();
                return keys.getLong(1);
            }
        }
    }

    private void insertSelection(Connection c, long runId, String slotId, BigDecimal effectiveWeight, int rank) throws SQLException {
        String sql = "INSERT INTO retrieval_selections(run_id, slot_id, effective_weight, rank_position) VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, runId);
            ps.setString(2, slotId);
            ps.setBigDecimal(3, effectiveWeight);
            ps.setInt(4, rank);
            ps.executeUpdate();
        }
    }

    private List<String> querySlotsForRun(Connection c, String runId) throws SQLException {
        String sql = "SELECT slot_id FROM retrieval_selection_audit WHERE run_id = ? ORDER BY effective_weight DESC, rank_position ASC";
        List<String> slots = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    slots.add(rs.getString("slot_id"));
                }
            }
        }
        return slots;
    }

    private String queryStatus(Connection c, String runId) throws SQLException {
        String sql = "SELECT status FROM retrieval_runs WHERE run_id = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getString("status");
            }
        }
    }

    private String queryFailedSlot(Connection c, String runId) throws SQLException {
        String sql = "SELECT failed_slot_id FROM retrieval_runs WHERE run_id = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getString("failed_slot_id");
            }
        }
    }

    private int countRows(Connection c, String table) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private int countSelectionsForInternalRun(Connection c, long internalRunId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM retrieval_selections WHERE run_id = ?")) {
            ps.setLong(1, internalRunId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private int countRunsByExternalId(Connection c, String runId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM retrieval_runs WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private int purgeRunsOlderThanDays(Connection c, int days) throws SQLException {
        String sql = "DELETE FROM retrieval_runs WHERE created_at < DATEADD('DAY', ?, CURRENT_TIMESTAMP)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, -days);
            return ps.executeUpdate();
        }
    }
}
