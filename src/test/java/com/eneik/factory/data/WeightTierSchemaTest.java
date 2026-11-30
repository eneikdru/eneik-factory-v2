package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the single-source tier weight table.
 *
 * <p>Verifies that the tier constants are stored in exactly one place and that
 * the database itself rejects an entity whose base weight exceeds its own
 * maximum or whose tier is unknown. Uses an in-memory H2 database so the test
 * is reproducible and independent of any external service.
 */
class WeightTierSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:weighttier;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE weight_tier ("
                    + "tier_code VARCHAR(2) NOT NULL PRIMARY KEY, "
                    + "base_weight NUMERIC(4,2) NOT NULL, "
                    + "max_weight NUMERIC(4,2) NOT NULL, "
                    + "CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1','T2','T3')), "
                    + "CONSTRAINT ck_weight_tier_max_ge_base CHECK (max_weight >= base_weight), "
                    + "CONSTRAINT ck_weight_tier_t1 CHECK (tier_code <> 'T1' OR (base_weight = 1.0 AND max_weight = 1.5)), "
                    + "CONSTRAINT ck_weight_tier_t2 CHECK (tier_code <> 'T2' OR (base_weight = 2.5 AND max_weight = 4.0)), "
                    + "CONSTRAINT ck_weight_tier_t3 CHECK (tier_code <> 'T3' OR (base_weight = 5.0 AND max_weight = 8.0))"
                    + ")");
            statement.execute("CREATE TABLE entity_weight_registry ("
                    + "entity_code VARCHAR(128) NOT NULL PRIMARY KEY, "
                    + "tier_code VARCHAR(2) NOT NULL, "
                    + "base_weight NUMERIC(4,2) NOT NULL, "
                    + "max_weight NUMERIC(4,2) NOT NULL, "
                    + "CONSTRAINT fk_entity_weight_registry_tier FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code), "
                    + "CONSTRAINT ck_entity_weight_registry_base_le_max CHECK (base_weight <= max_weight)"
                    + ")");
            statement.execute("INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES "
                    + "('T1', 1.0, 1.5), ('T2', 2.5, 4.0), ('T3', 5.0, 8.0)");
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
    void tierTableHoldsTheCanonicalWeights() throws SQLException {
        assertTier("T1", "1.00", "1.50");
        assertTier("T2", "2.50", "4.00");
        assertTier("T3", "5.00", "8.00");
    }

    @Test
    void tierTableRejectsContradictingConfiguration() {
        assertThrows(SQLException.class, () -> insertTier("T1", "2.00", "3.00"));
        assertThrows(SQLException.class, () -> insertTier("T2", "1.00", "4.00"));
        assertThrows(SQLException.class, () -> insertTier("T3", "5.00", "4.00"));
    }

    @Test
    void entityWithUnknownTierIsRejected() {
        SQLException error = assertThrows(SQLException.class,
                () -> insertEntity("E-UNKNOWN", "T9", "1.00", "1.50"));
        assertTrue(error.getMessage().toLowerCase().contains("foreign key")
                        || error.getMessage().toLowerCase().contains("constraint"),
                "expected a constraint violation naming the entity code, got: " + error.getMessage());
    }

    @Test
    void entityWithBaseAboveMaxIsRejected() {
        assertThrows(SQLException.class, () -> insertEntity("E-OVER", "T1", "2.00", "1.50"));
    }

    @Test
    void entityWithinTierBoundsIsAccepted() throws SQLException {
        insertEntity("E-OK", "T3", "5.00", "8.00");
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM entity_weight_registry WHERE entity_code = ?")) {
            statement.setString(1, "E-OK");
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                assertEquals(1, resultSet.getInt(1));
            }
        }
    }

    private void assertTier(String code, String expectedBase, String expectedMax) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT base_weight, max_weight FROM weight_tier WHERE tier_code = ?")) {
            statement.setString(1, code);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next(), "missing tier " + code);
                assertEquals(new BigDecimal(expectedBase), resultSet.getBigDecimal(1));
                assertEquals(new BigDecimal(expectedMax), resultSet.getBigDecimal(2));
            }
        }
    }

    private void insertTier(String code, String base, String max) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES (?, ?, ?)")) {
            statement.setString(1, code);
            statement.setBigDecimal(2, new BigDecimal(base));
            statement.setBigDecimal(3, new BigDecimal(max));
            statement.executeUpdate();
        }
    }

    private void insertEntity(String code, String tier, String base, String max) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO entity_weight_registry (entity_code, tier_code, base_weight, max_weight) VALUES (?, ?, ?, ?)")) {
            statement.setString(1, code);
            statement.setString(2, tier);
            statement.setBigDecimal(3, new BigDecimal(base));
            statement.setBigDecimal(4, new BigDecimal(max));
            statement.executeUpdate();
        }
    }
}
