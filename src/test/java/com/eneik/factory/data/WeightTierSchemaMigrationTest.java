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
 * source of the numeric constants, T1 is a hard ceiling, and the entity
 * registry rejects unknown tiers and base weights above their own maximum.
 */
class WeightTierSchemaMigrationTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:weight_tier_schema;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM 'classpath:db/migration/V20261129231509618__create_weight_tier_and_entity_registry.sql'");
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
    void tierTableCarriesTheExactConstants() throws SQLException {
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

        assertEquals(3, tiers.size(), "exactly three tiers must be stored");
        assertTier(tiers, "T3", "5.00", "8.00");
        assertTier(tiers, "T2", "2.50", "4.00");
        assertTier(tiers, "T1", "1.00", "1.50");
    }

    @Test
    void t1HardCeilingCannotBeRaised() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            SQLException raised = assertThrows(SQLException.class, () ->
                statement.executeUpdate("UPDATE weight_tier SET max_weight = 2.00 WHERE tier_code = 'T1'"));
            assertTrue(raised.getMessage().toLowerCase().contains("constraint"),
                "T1 ceiling violation must surface as a constraint error, got: " + raised.getMessage());
        }
    }

    @Test
    void unknownTierIsRejectedByForeignKey() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            assertThrows(SQLException.class, () -> statement.executeUpdate(
                "INSERT INTO entity_registry (entity_code, tier_code, base_weight, max_weight) "
                    + "VALUES ('ENTITY_X', 'T9', 1.00, 1.50)"));
        }
    }

    @Test
    void baseWeightAboveOwnMaximumIsRejected() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            assertThrows(SQLException.class, () -> statement.executeUpdate(
                "INSERT INTO entity_registry (entity_code, tier_code, base_weight, max_weight) "
                    + "VALUES ('ENTITY_Y', 'T2', 5.00, 4.00)"));
        }
    }

    @Test
    void validEntityIsStoredWithItsTierAndWeights() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(
                "INSERT INTO entity_registry (entity_code, tier_code, base_weight, max_weight) "
                    + "VALUES ('ENTITY_Z', 'T3', 5.00, 8.00)");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                 "SELECT tier_code, base_weight, max_weight FROM entity_registry WHERE entity_code = 'ENTITY_Z'")) {
            assertTrue(rs.next(), "entity must be readable after insert");
            assertEquals("T3", rs.getString("tier_code"));
            assertEquals(0, new BigDecimal("5.00").compareTo(rs.getBigDecimal("base_weight")));
            assertEquals(0, new BigDecimal("8.00").compareTo(rs.getBigDecimal("max_weight")));
        }
    }

    private static void assertTier(Map<String, BigDecimal[]> tiers, String code, String base, String max) {
        BigDecimal[] weights = tiers.get(code);
        assertTrue(weights != null, "tier " + code + " must exist");
        assertEquals(0, new BigDecimal(base).compareTo(weights[0]),
            "tier " + code + " base weight must be " + base);
        assertEquals(0, new BigDecimal(max).compareTo(weights[1]),
            "tier " + code + " max weight must be " + max);
    }
}
