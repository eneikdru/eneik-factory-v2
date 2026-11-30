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
 * Verifies the tiered weight metadata schema: the tier table is the single source of
 * truth for base/max weights, and storage-level constraints reject contradictions.
 */
class WeightTierSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:weight_tier_schema;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE weight_tier ("
                    + "tier_code VARCHAR(2) NOT NULL, "
                    + "base_weight NUMERIC(6,2) NOT NULL, "
                    + "max_weight NUMERIC(6,2) NOT NULL, "
                    + "CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code), "
                    + "CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')), "
                    + "CONSTRAINT ck_weight_tier_base_positive CHECK (base_weight > 0), "
                    + "CONSTRAINT ck_weight_tier_max_positive CHECK (max_weight > 0), "
                    + "CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight))");
            statement.execute("CREATE TABLE entity_registry ("
                    + "entity_code VARCHAR(128) NOT NULL, "
                    + "tier_code VARCHAR(2) NOT NULL, "
                    + "CONSTRAINT pk_entity_registry PRIMARY KEY (entity_code), "
                    + "CONSTRAINT fk_entity_registry_tier FOREIGN KEY (tier_code) "
                    + "REFERENCES weight_tier (tier_code))");
            statement.execute("INSERT INTO weight_tier (tier_code, base_weight, max_weight) "
                    + "VALUES ('T1', 1.00, 1.50)");
            statement.execute("INSERT INTO weight_tier (tier_code, base_weight, max_weight) "
                    + "VALUES ('T2', 2.50, 4.00)");
            statement.execute("INSERT INTO weight_tier (tier_code, base_weight, max_weight) "
                    + "VALUES ('T3', 5.00, 8.00)");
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
    void tierTableCarriesCanonicalBaseAndMaxWeights() throws SQLException {
        Map<String, BigDecimal[]> tiers = new HashMap<>();
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT tier_code, base_weight, max_weight FROM weight_tier")) {
            while (rs.next()) {
                tiers.put(rs.getString("tier_code"), new BigDecimal[] {
                        rs.getBigDecimal("base_weight"),
                        rs.getBigDecimal("max_weight")
                });
            }
        }

        assertEquals(3, tiers.size());
        assertTier(tiers, "T1", "1.00", "1.50");
        assertTier(tiers, "T2", "2.50", "4.00");
        assertTier(tiers, "T3", "5.00", "8.00");
    }

    @Test
    void t3OutranksT2OutranksT1InStoredBaseWeights() throws SQLException {
        BigDecimal t1 = baseWeight("T1");
        BigDecimal t2 = baseWeight("T2");
        BigDecimal t3 = baseWeight("T3");

        assertTrue(t3.compareTo(t2) > 0, "T3 base weight must exceed T2");
        assertTrue(t2.compareTo(t1) > 0, "T2 base weight must exceed T1");
    }

    @Test
    void baseWeightAboveOwnMaximumIsRejectedByStorage() {
        SQLException failure = assertThrows(SQLException.class, () -> execute(
                "INSERT INTO weight_tier (tier_code, base_weight, max_weight) "
                        + "VALUES ('T1', 2.00, 1.50)"));
        assertTrue(failure.getMessage().toUpperCase().contains("CK_WEIGHT_TIER_BASE_LE_MAX")
                || failure.getMessage().toUpperCase().contains("CHECK"),
                "expected a CHECK constraint violation, got: " + failure.getMessage());
    }

    @Test
    void unknownTierCodeIsRejectedByStorage() {
        SQLException failure = assertThrows(SQLException.class, () -> execute(
                "INSERT INTO weight_tier (tier_code, base_weight, max_weight) "
                        + "VALUES ('T4', 1.00, 2.00)"));
        assertTrue(failure.getMessage().toUpperCase().contains("CK_WEIGHT_TIER_CODE")
                || failure.getMessage().toUpperCase().contains("CHECK"),
                "expected a CHECK constraint violation, got: " + failure.getMessage());
    }

    @Test
    void entityWithUnknownTierIsRejectedByForeignKey() {
        SQLException failure = assertThrows(SQLException.class, () -> execute(
                "INSERT INTO entity_registry (entity_code, tier_code) VALUES ('E-UNKNOWN', 'T9')"));
        assertTrue(failure.getMessage().toUpperCase().contains("FK_ENTITY_REGISTRY_TIER")
                || failure.getMessage().toUpperCase().contains("REFERENTIAL"),
                "expected a foreign key violation, got: " + failure.getMessage());
    }

    @Test
    void entityCarriesItsTierFromTheSingleTierTable() throws SQLException {
        execute("INSERT INTO entity_registry (entity_code, tier_code) VALUES ('E-ALPHA', 'T3')");

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT t.base_weight, t.max_weight FROM entity_registry e "
                                + "JOIN weight_tier t ON t.tier_code = e.tier_code "
                                + "WHERE e.entity_code = 'E-ALPHA'")) {
            assertTrue(rs.next(), "expected the registered entity to resolve its tier");
            assertEquals(0, new BigDecimal("5.00").compareTo(rs.getBigDecimal("base_weight")));
            assertEquals(0, new BigDecimal("8.00").compareTo(rs.getBigDecimal("max_weight")));
        }
    }

    private BigDecimal baseWeight(String tierCode) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT base_weight FROM weight_tier WHERE tier_code = '" + tierCode + "'")) {
            assertTrue(rs.next(), "missing tier " + tierCode);
            return rs.getBigDecimal("base_weight");
        }
    }

    private void execute(String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static void assertTier(
            Map<String, BigDecimal[]> tiers, String code, String base, String max) {
        BigDecimal[] weights = tiers.get(code);
        assertTrue(weights != null, "missing tier " + code);
        assertEquals(0, new BigDecimal(base).compareTo(weights[0]), code + " base weight");
        assertEquals(0, new BigDecimal(max).compareTo(weights[1]), code + " max weight");
    }
}
