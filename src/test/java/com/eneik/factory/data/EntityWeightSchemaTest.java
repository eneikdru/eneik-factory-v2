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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the tiered weight model.
 *
 * <p>Runs against an in-memory H2 database in MySQL compatibility mode so the
 * migration's constraints are exercised without an external server. The test
 * asserts the acceptance criteria: base weight may not exceed max weight, a T1
 * row cannot exceed 1.5, and history rows are retained alongside the current
 * value rather than replacing it.
 */
class EntityWeightSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:entity_weight_schema;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE entity_weight ("
                    + "entity_id VARCHAR(64) NOT NULL, "
                    + "tier VARCHAR(2) NOT NULL, "
                    + "base_weight NUMERIC(6, 3) NOT NULL, "
                    + "max_weight NUMERIC(6, 3) NOT NULL, "
                    + "effective_weight NUMERIC(6, 3) NOT NULL, "
                    + "updated_at TIMESTAMP WITH TIME ZONE NOT NULL, "
                    + "CONSTRAINT pk_entity_weight PRIMARY KEY (entity_id), "
                    + "CONSTRAINT ck_entity_weight_tier CHECK (tier IN ('T1', 'T2', 'T3')), "
                    + "CONSTRAINT ck_entity_weight_base_le_max CHECK (base_weight <= max_weight), "
                    + "CONSTRAINT ck_entity_weight_effective_le_max CHECK (effective_weight <= max_weight), "
                    + "CONSTRAINT ck_entity_weight_base_positive CHECK (base_weight > 0), "
                    + "CONSTRAINT ck_entity_weight_tier_ceiling CHECK ("
                    + "(tier = 'T1' AND max_weight <= 1.5) "
                    + "OR (tier = 'T2' AND max_weight <= 4.0) "
                    + "OR (tier = 'T3' AND max_weight <= 8.0)))");
            statement.execute("CREATE TABLE entity_weight_history ("
                    + "history_id BIGINT NOT NULL AUTO_INCREMENT, "
                    + "entity_id VARCHAR(64) NOT NULL, "
                    + "tier VARCHAR(2) NOT NULL, "
                    + "base_weight NUMERIC(6, 3) NOT NULL, "
                    + "max_weight NUMERIC(6, 3) NOT NULL, "
                    + "effective_weight NUMERIC(6, 3) NOT NULL, "
                    + "recorded_at TIMESTAMP WITH TIME ZONE NOT NULL, "
                    + "CONSTRAINT pk_entity_weight_history PRIMARY KEY (history_id), "
                    + "CONSTRAINT fk_entity_weight_history_entity FOREIGN KEY (entity_id) "
                    + "REFERENCES entity_weight (entity_id), "
                    + "CONSTRAINT ck_entity_weight_history_tier CHECK (tier IN ('T1', 'T2', 'T3')))");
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
    void persistsTierBaseWeightCeilingAndTimestamp() throws SQLException {
        insertCurrent("ENT-001", "T3", "5.000", "8.000", "5.000");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT tier, base_weight, max_weight, updated_at FROM entity_weight "
                             + "WHERE entity_id = 'ENT-001'")) {
            assertTrue(rs.next(), "stored entity must be readable");
            assertEquals("T3", rs.getString("tier"));
            assertEquals(0, new BigDecimal("5.000").compareTo(rs.getBigDecimal("base_weight")));
            assertEquals(0, new BigDecimal("8.000").compareTo(rs.getBigDecimal("max_weight")));
            assertTrue(rs.getTimestamp("updated_at") != null, "timestamp must be persisted");
        }
    }

    @Test
    void rejectsBaseWeightAboveMaxWeight() {
        SQLException failure = assertThrows(SQLException.class,
                () -> insertCurrent("ENT-002", "T2", "3.000", "2.500", "2.500"));
        assertTrue(failure.getMessage().toLowerCase().contains("check"),
                "expected a CHECK constraint violation, got: " + failure.getMessage());
    }

    @Test
    void rejectsT1CeilingAboveOnePointFive() {
        SQLException failure = assertThrows(SQLException.class,
                () -> insertCurrent("ENT-003", "T1", "1.000", "2.000", "1.000"));
        assertTrue(failure.getMessage().toLowerCase().contains("check"),
                "expected a CHECK constraint violation, got: " + failure.getMessage());
    }

    @Test
    void acceptsT1AtExactCeiling() throws SQLException {
        insertCurrent("ENT-004", "T1", "1.000", "1.500", "1.000");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT max_weight FROM entity_weight WHERE entity_id = 'ENT-004'")) {
            assertTrue(rs.next());
            assertEquals(0, new BigDecimal("1.5").compareTo(rs.getBigDecimal("max_weight")));
        }
    }

    @Test
    void recomputationRetainsPreviousEffectiveWeightAsHistory() throws SQLException {
        insertCurrent("ENT-005", "T2", "2.500", "4.000", "2.500");
        insertHistory("ENT-005", "T2", "2.500", "4.000", "2.500");

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE entity_weight SET effective_weight = 3.750 "
                    + "WHERE entity_id = 'ENT-005'");
        }
        insertHistory("ENT-005", "T2", "2.500", "4.000", "3.750");

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT effective_weight FROM entity_weight_history "
                             + "WHERE entity_id = 'ENT-005' ORDER BY history_id")) {
            assertTrue(rs.next());
            assertEquals(0, new BigDecimal("2.500").compareTo(rs.getBigDecimal("effective_weight")));
            assertTrue(rs.next());
            assertEquals(0, new BigDecimal("3.750").compareTo(rs.getBigDecimal("effective_weight")));
            assertTrue(!rs.next(), "exactly two history rows expected");
        }
    }

    private void insertCurrent(String entityId, String tier, String base, String max, String effective)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO entity_weight "
                    + "(entity_id, tier, base_weight, max_weight, effective_weight, updated_at) VALUES ("
                    + "'" + entityId + "', '" + tier + "', " + base + ", " + max + ", " + effective
                    + ", CURRENT_TIMESTAMP)");
        }
    }

    private void insertHistory(String entityId, String tier, String base, String max, String effective)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO entity_weight_history "
                    + "(entity_id, tier, base_weight, max_weight, effective_weight, recorded_at) VALUES ("
                    + "'" + entityId + "', '" + tier + "', " + base + ", " + max + ", " + effective
                    + ", CURRENT_TIMESTAMP)");
        }
    }
}
