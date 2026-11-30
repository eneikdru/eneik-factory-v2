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
 * Verifies the tiered weight metadata schema: the tier table is the single
 * source of the T1/T2/T3 base and maximum weights, and the entity table
 * refuses a base weight above its own maximum.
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
                    + "CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight))");
            statement.execute("CREATE TABLE weighted_entity ("
                    + "entity_code VARCHAR(128) NOT NULL PRIMARY KEY, "
                    + "tier_code VARCHAR(2) NOT NULL, "
                    + "base_weight NUMERIC(4,2) NOT NULL, "
                    + "max_weight NUMERIC(4,2) NOT NULL, "
                    + "CONSTRAINT fk_weighted_entity_tier FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code), "
                    + "CONSTRAINT ck_weighted_entity_base_le_max CHECK (base_weight <= max_weight))");
            statement.execute("INSERT INTO weight_tier VALUES ('T1', 1.00, 1.50)");
            statement.execute("INSERT INTO weight_tier VALUES ('T2', 2.50, 4.00)");
            statement.execute("INSERT INTO weight_tier VALUES ('T3', 5.00, 8.00)");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        connection.close();
    }

    @Test
    void tierTableHoldsTheCanonicalWeights() throws SQLException {
        assertTier("T1", "1.00", "1.50");
        assertTier("T2", "2.50", "4.00");
        assertTier("T3", "5.00", "8.00");
    }

    @Test
    void tierOrderingIsStoredNotAssumed() throws SQLException {
        BigDecimal t1 = maxWeight("T1");
        BigDecimal t2 = maxWeight("T2");
        BigDecimal t3 = maxWeight("T3");
        assertTrue(t1.compareTo(t2) < 0, "T1 max must be below T2 max");
        assertTrue(t2.compareTo(t3) < 0, "T2 max must be below T3 max");
    }

    @Test
    void entityWithBaseAboveItsMaximumIsRejected() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            assertThrows(SQLException.class, () -> statement.execute(
                    "INSERT INTO weighted_entity VALUES ('E-BAD', 'T1', 2.00, 1.50)"));
        }
    }

    @Test
    void entityWithUnknownTierIsRejected() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            assertThrows(SQLException.class, () -> statement.execute(
                    "INSERT INTO weighted_entity VALUES ('E-UNKNOWN', 'T9', 1.00, 1.50)"));
        }
    }

    @Test
    void entityWithinItsTierBoundsIsAccepted() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO weighted_entity VALUES ('E-OK', 'T2', 2.50, 4.00)");
        }
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT tier_code FROM weighted_entity WHERE entity_code = 'E-OK'")) {
            assertTrue(resultSet.next());
            assertEquals("T2", resultSet.getString(1));
        }
    }

    private void assertTier(String code, String expectedBase, String expectedMax) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT base_weight, max_weight FROM weight_tier WHERE tier_code = '" + code + "'")) {
            assertTrue(resultSet.next(), "tier " + code + " must exist");
            assertEquals(0, new BigDecimal(expectedBase).compareTo(resultSet.getBigDecimal(1)));
            assertEquals(0, new BigDecimal(expectedMax).compareTo(resultSet.getBigDecimal(2)));
        }
    }

    private BigDecimal maxWeight(String code) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT max_weight FROM weight_tier WHERE tier_code = '" + code + "'")) {
            assertTrue(resultSet.next());
            return resultSet.getBigDecimal(1);
        }
    }
}
