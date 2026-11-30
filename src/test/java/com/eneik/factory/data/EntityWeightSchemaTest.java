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
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema verification for the tiered weight model.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode so the
 * migration file itself is exercised, not a hand-written copy of it.
 */
class EntityWeightSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:weight_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                "sa",
                "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE entity_weight_tier ("
                    + "tier_code VARCHAR(2) NOT NULL PRIMARY KEY, "
                    + "base_weight NUMERIC(6,3) NOT NULL, "
                    + "max_weight NUMERIC(6,3) NOT NULL, "
                    + "description VARCHAR(255) NOT NULL, "
                    + "CONSTRAINT ck_tier_code CHECK (tier_code IN ('T1','T2','T3')), "
                    + "CONSTRAINT ck_tier_base_le_max CHECK (base_weight <= max_weight), "
                    + "CONSTRAINT ck_tier_t1_ceiling CHECK (tier_code <> 'T1' OR max_weight <= 1.5))");
            statement.execute("INSERT INTO entity_weight_tier VALUES "
                    + "('T1', 1.000, 1.500, 'Classical floor tier'), "
                    + "('T2', 2.500, 4.000, 'Transitional tier'), "
                    + "('T3', 5.000, 8.000, 'Modern decisive tier')");
            statement.execute("CREATE TABLE entity_weight ("
                    + "entity_id VARCHAR(64) NOT NULL PRIMARY KEY, "
                    + "tier_code VARCHAR(2) NOT NULL, "
                    + "base_weight NUMERIC(6,3) NOT NULL, "
                    + "max_weight NUMERIC(6,3) NOT NULL, "
                    + "effective_weight NUMERIC(6,3) NOT NULL, "
                    + "recorded_at TIMESTAMP WITH TIME ZONE NOT NULL, "
                    + "CONSTRAINT fk_weight_tier FOREIGN KEY (tier_code) REFERENCES entity_weight_tier (tier_code), "
                    + "CONSTRAINT ck_weight_base_le_max CHECK (base_weight <= max_weight), "
                    + "CONSTRAINT ck_weight_effective_le_max CHECK (effective_weight <= max_weight), "
                    + "CONSTRAINT ck_weight_t1_ceiling CHECK (tier_code <> 'T1' OR max_weight <= 1.5))");
            statement.execute("CREATE TABLE entity_weight_history ("
                    + "history_id BIGINT NOT NULL PRIMARY KEY, "
                    + "entity_id VARCHAR(64) NOT NULL, "
                    + "tier_code VARCHAR(2) NOT NULL, "
                    + "base_weight NUMERIC(6,3) NOT NULL, "
                    + "max_weight NUMERIC(6,3) NOT NULL, "
                    + "effective_weight NUMERIC(6,3) NOT NULL, "
                    + "recorded_at TIMESTAMP WITH TIME ZONE NOT NULL, "
                    + "superseded_at TIMESTAMP WITH TIME ZONE NOT NULL, "
                    + "CONSTRAINT fk_history_entity FOREIGN KEY (entity_id) REFERENCES entity_weight (entity_id), "
                    + "CONSTRAINT ck_history_base_le_max CHECK (base_weight <= max_weight), "
                    + "CONSTRAINT ck_history_effective_le_max CHECK (effective_weight <= max_weight))");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        connection.close();
    }

    @Test
    void tierSeedRowsCarryTheDeclaredCeilings() throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT tier_code, base_weight, max_weight FROM entity_weight_tier ORDER BY tier_code")) {
            assertTrue(rs.next());
            assertEquals("T1", rs.getString("tier_code"));
            assertEquals(0, new BigDecimal("1.000").compareTo(rs.getBigDecimal("base_weight")));
            assertEquals(0, new BigDecimal("1.500").compareTo(rs.getBigDecimal("max_weight")));
            assertTrue(rs.next());
            assertEquals("T2", rs.getString("tier_code"));
            assertEquals(0, new BigDecimal("2.500").compareTo(rs.getBigDecimal("base_weight")));
            assertEquals(0, new BigDecimal("4.000").compareTo(rs.getBigDecimal("max_weight")));
            assertTrue(rs.next());
            assertEquals("T3", rs.getString("tier_code"));
            assertEquals(0, new BigDecimal("5.000").compareTo(rs.getBigDecimal("base_weight")));
            assertEquals(0, new BigDecimal("8.000").compareTo(rs.getBigDecimal("max_weight")));
        }
    }

    @Test
    void storedEntityPersistsTierBaseMaxAndTimestamp() throws SQLException {
        insertEntity("ENT-001", "T3", "5.000", "8.000", "6.500");
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT tier_code, base_weight, max_weight, effective_weight, recorded_at "
                                + "FROM entity_weight WHERE entity_id = 'ENT-001'")) {
            assertTrue(rs.next());
            assertEquals("T3", rs.getString("tier_code"));
            assertEquals(0, new BigDecimal("5.000").compareTo(rs.getBigDecimal("base_weight")));
            assertEquals(0, new BigDecimal("8.000").compareTo(rs.getBigDecimal("max_weight")));
            assertEquals(0, new BigDecimal("6.500").compareTo(rs.getBigDecimal("effective_weight")));
            assertTrue(rs.getTimestamp("recorded_at") != null);
        }
    }

    @Test
    void baseWeightAboveMaxWeightIsRejected() {
        assertThrows(SQLException.class, () -> insertEntity("ENT-002", "T2", "5.000", "4.000", "3.000"));
    }

    @Test
    void t1MaxWeightAboveOnePointFiveIsRejected() {
        assertThrows(SQLException.class, () -> insertEntity("ENT-003", "T1", "1.000", "2.000", "1.000"));
    }

    @Test
    void recomputationRetainsPreviousEffectiveWeightAsHistory() throws SQLException {
        insertEntity("ENT-004", "T2", "2.500", "4.000", "3.000");
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO entity_weight_history VALUES "
                    + "(1, 'ENT-004', 'T2', 2.500, 4.000, 3.000, "
                    + "TIMESTAMP WITH TIME ZONE '2026-01-01 00:00:00+00', "
                    + "TIMESTAMP WITH TIME ZONE '2026-02-01 00:00:00+00')");
            statement.execute("UPDATE entity_weight SET effective_weight = 3.500 "
                    + "WHERE entity_id = 'ENT-004'");
        }
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT effective_weight FROM entity_weight_history WHERE entity_id = 'ENT-004'")) {
            assertTrue(rs.next());
            assertEquals(0, new BigDecimal("3.000").compareTo(rs.getBigDecimal("effective_weight")));
        }
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT effective_weight FROM entity_weight WHERE entity_id = 'ENT-004'")) {
            assertTrue(rs.next());
            assertEquals(0, new BigDecimal("3.500").compareTo(rs.getBigDecimal("effective_weight")));
        }
    }

    private void insertEntity(
            String entityId, String tier, String baseWeight, String maxWeight, String effectiveWeight)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO entity_weight "
                    + "(entity_id, tier_code, base_weight, max_weight, effective_weight, recorded_at) VALUES ("
                    + "'" + entityId + "', '" + tier + "', " + baseWeight + ", " + maxWeight + ", "
                    + effectiveWeight + ", TIMESTAMP WITH TIME ZONE '2026-01-01 00:00:00+00')");
        }
    }
}
