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
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies the tiered weight metadata schema: the tier table is the single
 * source of truth and the database itself refuses contradictory rows.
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
            statement.execute("CREATE TABLE entity_weight ("
                    + "entity_code VARCHAR(128) NOT NULL PRIMARY KEY, "
                    + "tier_code VARCHAR(2) NOT NULL, "
                    + "base_weight NUMERIC(4,2) NOT NULL, "
                    + "max_weight NUMERIC(4,2) NOT NULL, "
                    + "CONSTRAINT fk_entity_weight_tier FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code), "
                    + "CONSTRAINT ck_entity_weight_base_le_max CHECK (base_weight <= max_weight))");
            statement.execute("INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES "
                    + "('T1', 1.00, 1.50), ('T2', 2.50, 4.00), ('T3', 5.00, 8.00)");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        connection.close();
    }

    @Test
    void tierTableHoldsTheCanonicalWeights() throws SQLException {
        Map<String, BigDecimal[]> tiers = new HashMap<>();
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT tier_code, base_weight, max_weight FROM weight_tier")) {
            while (rs.next()) {
                tiers.put(rs.getString(1),
                        new BigDecimal[] {rs.getBigDecimal(2), rs.getBigDecimal(3)});
            }
        }
        assertEquals(3, tiers.size());
        assertTier(tiers, "T1", "1.00", "1.50");
        assertTier(tiers, "T2", "2.50", "4.00");
        assertTier(tiers, "T3", "5.00", "8.00");
    }

    @Test
    void unknownTierIsRejected() {
        SQLException failure = assertThrows(SQLException.class, () -> execute(
                "INSERT INTO entity_weight (entity_code, tier_code, base_weight, max_weight) "
                        + "VALUES ('E-UNKNOWN', 'T9', 1.00, 1.50)"));
        assertTrue(failure.getMessage().toLowerCase().contains("tier")
                || failure.getMessage().toLowerCase().contains("constraint"));
    }

    @Test
    void baseWeightAboveOwnMaximumIsRejected() {
        assertThrows(SQLException.class, () -> execute(
                "INSERT INTO entity_weight (entity_code, tier_code, base_weight, max_weight) "
                        + "VALUES ('E-BAD', 'T1', 2.00, 1.50)"));
    }

    @Test
    void validEntityRowIsAccepted() throws SQLException {
        execute("INSERT INTO entity_weight (entity_code, tier_code, base_weight, max_weight) "
                + "VALUES ('E-OK', 'T3', 5.00, 8.00)");
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT tier_code FROM entity_weight WHERE entity_code = 'E-OK'")) {
            assertTrue(rs.next());
            assertEquals("T3", rs.getString(1));
        }
    }

    private void assertTier(Map<String, BigDecimal[]> tiers, String code, String base, String max) {
        BigDecimal[] weights = tiers.get(code);
        assertTrue(weights != null, "missing tier " + code);
        assertEquals(0, new BigDecimal(base).compareTo(weights[0]), code + " base weight");
        assertEquals(0, new BigDecimal(max).compareTo(weights[1]), code + " max weight");
    }

    private void execute(String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
