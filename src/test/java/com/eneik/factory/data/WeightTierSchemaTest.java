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
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the tiered weight metadata model.
 *
 * <p>Verifies the acceptance criteria that the tier table is the single source of
 * truth for T1/T2/T3 weights, that T3 outranks T2 outranks T1 as a stored fact,
 * that T1 can never exceed 1.5, and that an entity with an unknown tier or a base
 * weight above its own maximum is rejected deterministically by the database.
 */
class WeightTierSchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129231509618__create_weight_tier_and_entity_registry.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:weighttier;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("RUNSCRIPT FROM '" + MIGRATION + "'");
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void tierTableCarriesTheSingleSourceOfTruth() throws Exception {
        Map<String, BigDecimal[]> tiers = readTiers();

        assertEquals(3, tiers.size(), "exactly three tiers must be stored");
        assertTier(tiers, "T1", "1.0", "1.5");
        assertTier(tiers, "T2", "2.5", "4.0");
        assertTier(tiers, "T3", "5.0", "8.0");
    }

    @Test
    void tierOrderingIsAStoredFact() throws Exception {
        Map<String, BigDecimal[]> tiers = readTiers();

        BigDecimal t1Base = tiers.get("T1")[0];
        BigDecimal t2Base = tiers.get("T2")[0];
        BigDecimal t3Base = tiers.get("T3")[0];

        assertTrue(t3Base.compareTo(t2Base) > 0, "T3 base must outrank T2 base");
        assertTrue(t2Base.compareTo(t1Base) > 0, "T2 base must outrank T1 base");
    }

    @Test
    void t1CeilingCannotBeRaisedAboveOnePointFive() throws Exception {
        SQLException failure = assertThrows(SQLException.class, () -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE weight_tier SET max_weight = ? WHERE tier_code = 'T1'")) {
                statement.setBigDecimal(1, new BigDecimal("2.0"));
                statement.executeUpdate();
            }
        });
        assertTrue(failure.getMessage().toUpperCase().contains("CK_WEIGHT_TIER_T1_CEILING"),
                "T1 ceiling violation must name the constraint, got: " + failure.getMessage());
    }

    @Test
    void entityWithUnknownTierIsRejected() throws Exception {
        SQLException failure = assertThrows(SQLException.class, () -> insertEntity("E-UNKNOWN", "T9", "1.0", "1.5"));
        assertTrue(failure.getMessage().toUpperCase().contains("FK_ENTITY_REGISTRY_TIER"),
                "unknown tier must fail on the tier foreign key, got: " + failure.getMessage());
    }

    @Test
    void entityWithBaseAboveItsOwnMaximumIsRejected() throws Exception {
        SQLException failure = assertThrows(SQLException.class, () -> insertEntity("E-BAD", "T2", "5.0", "4.0"));
        assertTrue(failure.getMessage().toUpperCase().contains("CK_ENTITY_REGISTRY_BASE_LE_MAX"),
                "base > max must fail on the base/max check, got: " + failure.getMessage());
    }

    @Test
    void validEntityCarriesTierBaseAndMax() throws Exception {
        insertEntity("E-OK", "T3", "5.0", "8.0");

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT tier_code, base_weight, max_weight FROM entity_registry WHERE entity_code = ?")) {
            statement.setString(1, "E-OK");
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next(), "inserted entity must be readable");
                assertEquals("T3", resultSet.getString("tier_code"));
                assertEquals(0, new BigDecimal("5.0").compareTo(resultSet.getBigDecimal("base_weight")));
                assertEquals(0, new BigDecimal("8.0").compareTo(resultSet.getBigDecimal("max_weight")));
            }
        }
    }

    private Map<String, BigDecimal[]> readTiers() throws SQLException {
        Map<String, BigDecimal[]> tiers = new HashMap<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT tier_code, base_weight, max_weight FROM weight_tier")) {
            while (resultSet.next()) {
                tiers.put(resultSet.getString("tier_code"), new BigDecimal[] {
                        resultSet.getBigDecimal("base_weight"),
                        resultSet.getBigDecimal("max_weight")
                });
            }
        }
        return tiers;
    }

    private void assertTier(Map<String, BigDecimal[]> tiers, String code, String base, String max) {
        BigDecimal[] weights = tiers.get(code);
        assertTrue(weights != null, "tier " + code + " must be present");
        assertEquals(0, new BigDecimal(base).compareTo(weights[0]), code + " base weight");
        assertEquals(0, new BigDecimal(max).compareTo(weights[1]), code + " max weight");
    }

    private void insertEntity(String code, String tier, String base, String max) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO entity_registry (entity_code, tier_code, base_weight, max_weight) VALUES (?, ?, ?, ?)")) {
            statement.setString(1, code);
            statement.setString(2, tier);
            statement.setBigDecimal(3, new BigDecimal(base));
            statement.setBigDecimal(4, new BigDecimal(max));
            statement.executeUpdate();
        }
    }
}
