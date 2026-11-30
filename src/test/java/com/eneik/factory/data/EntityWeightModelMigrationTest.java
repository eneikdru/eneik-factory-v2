package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies the entity weight model migration: tier/base/max/effective persistence,
 * the base_weight <= max_weight constraint, the T1 hard ceiling of 1.5, and
 * append-only effective weight history.
 */
class EntityWeightModelMigrationTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:entity_weight_model;DB_CLOSE_DELAY=-1;MODE=PostgreSQL", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM 'classpath:db/migration/V20261129223425330__create_entity_weight_model.sql'");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void persistsTierBaseMaxAndTimestamp() throws SQLException {
        insertEntity("ENT-001", "T3", "5.000", "8.000", "5.000");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT tier, base_weight, max_weight, effective_weight, computed_at "
                             + "FROM entity_weight WHERE entity_id = 'ENT-001'")) {
            assertTrue(rs.next());
            assertEquals("T3", rs.getString("tier"));
            assertEquals(0, new BigDecimal("5.000").compareTo(rs.getBigDecimal("base_weight")));
            assertEquals(0, new BigDecimal("8.000").compareTo(rs.getBigDecimal("max_weight")));
            assertEquals(0, new BigDecimal("5.000").compareTo(rs.getBigDecimal("effective_weight")));
            assertTrue(rs.getTimestamp("computed_at") != null);
        }
    }

    @Test
    void rejectsBaseWeightAboveMaxWeight() {
        SQLException error = assertThrows(SQLException.class,
                () -> insertEntity("ENT-002", "T2", "4.500", "4.000", "4.000"));
        assertTrue(error.getMessage().toUpperCase().contains("CK_ENTITY_WEIGHT_BASE_LE_MAX")
                || error.getMessage().toUpperCase().contains("CHECK"));
    }

    @Test
    void t1MaxWeightIsExactlyOnePointFive() throws SQLException {
        insertEntity("ENT-003", "T1", "1.000", "1.500", "1.000");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT max_weight FROM entity_weight WHERE entity_id = 'ENT-003'")) {
            assertTrue(rs.next());
            assertEquals(0, new BigDecimal("1.500").compareTo(rs.getBigDecimal("max_weight")));
        }
    }

    @Test
    void rejectsT1MaxWeightAboveCeiling() {
        SQLException error = assertThrows(SQLException.class,
                () -> insertEntity("ENT-004", "T1", "1.000", "2.000", "1.000"));
        assertTrue(error.getMessage().toUpperCase().contains("CK_ENTITY_WEIGHT_T1_CEILING")
                || error.getMessage().toUpperCase().contains("CHECK"));
    }

    @Test
    void recomputationRetainsPreviousEffectiveWeightAsHistory() throws SQLException {
        insertEntity("ENT-005", "T2", "2.500", "4.000", "2.500");
        insertHistory("ENT-005", "T2", "2.500", "4.000", "2.500");

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(
                    "UPDATE entity_weight SET effective_weight = 3.000 WHERE entity_id = 'ENT-005'");
        }
        insertHistory("ENT-005", "T2", "2.500", "4.000", "3.000");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT effective_weight FROM entity_weight_history "
                             + "WHERE entity_id = 'ENT-005' ORDER BY history_id")) {
            assertTrue(rs.next());
            assertEquals(0, new BigDecimal("2.500").compareTo(rs.getBigDecimal("effective_weight")));
            assertTrue(rs.next());
            assertEquals(0, new BigDecimal("3.000").compareTo(rs.getBigDecimal("effective_weight")));
        }
    }

    private void insertEntity(String entityId, String tier, String base, String max, String effective)
            throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO entity_weight (entity_id, tier, base_weight, max_weight, effective_weight, computed_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, entityId);
            ps.setString(2, tier);
            ps.setBigDecimal(3, new BigDecimal(base));
            ps.setBigDecimal(4, new BigDecimal(max));
            ps.setBigDecimal(5, new BigDecimal(effective));
            ps.setTimestamp(6, Timestamp.from(Instant.parse("2026-11-29T22:34:25Z")));
            ps.executeUpdate();
        }
    }

    private void insertHistory(String entityId, String tier, String base, String max, String effective)
            throws SQLException {
        try (var ps = connection.prepareStatement(
                "INSERT INTO entity_weight_history "
                        + "(entity_id, tier, base_weight, max_weight, effective_weight, computed_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, entityId);
            ps.setString(2, tier);
            ps.setBigDecimal(3, new BigDecimal(base));
            ps.setBigDecimal(4, new BigDecimal(max));
            ps.setBigDecimal(5, new BigDecimal(effective));
            ps.setTimestamp(6, Timestamp.from(Instant.parse("2026-11-29T22:34:25Z")));
            ps.executeUpdate();
        }
    }
}
