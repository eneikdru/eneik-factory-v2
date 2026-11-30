package com.eneik.factory.data;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the tiered weight metadata schema created by
 * V20261129231509618__create_weight_tier_and_entity_registry.sql.
 *
 * <p>The tier table is the single source of truth for base/max weights:
 * T3 (5.0/8.0) &gt;&gt; T2 (2.5/4.0) &gt;&gt; T1 (1.0/1.5). These assertions fail
 * loudly if the constants ever drift or if the integrity constraints are
 * dropped from the schema.</p>
 */
class WeightTierSchemaMigrationTest {

    private String jdbcUrl;

    @BeforeEach
    void migrateFreshDatabase() {
        jdbcUrl = "jdbc:h2:mem:weight_tier_" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE";
        Flyway.configure()
                .dataSource(jdbcUrl, "sa", "")
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .load()
                .migrate();
    }

    @Test
    void tierTableCarriesTheSingleSourceOfTruthConstants() throws SQLException {
        Map<String, BigDecimal[]> expected = new LinkedHashMap<>();
        expected.put("T1", new BigDecimal[] {new BigDecimal("1.00"), new BigDecimal("1.50")});
        expected.put("T2", new BigDecimal[] {new BigDecimal("2.50"), new BigDecimal("4.00")});
        expected.put("T3", new BigDecimal[] {new BigDecimal("5.00"), new BigDecimal("8.00")});

        Map<String, BigDecimal[]> actual = new LinkedHashMap<>();
        try (Connection connection = open();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT tier_code, base_weight, max_weight FROM weight_tier ORDER BY tier_code")) {
            while (rs.next()) {
                actual.put(
                        rs.getString("tier_code"),
                        new BigDecimal[] {
                                rs.getBigDecimal("base_weight"),
                                rs.getBigDecimal("max_weight")
                        });
            }
        }

        assertEquals(expected.keySet(), actual.keySet(), "exactly T1, T2 and T3 must be seeded");
        for (Map.Entry<String, BigDecimal[]> entry : expected.entrySet()) {
            BigDecimal[] want = entry.getValue();
            BigDecimal[] got = actual.get(entry.getKey());
            assertEquals(0, want[0].compareTo(got[0]),
                    entry.getKey() + " base_weight must be " + want[0]);
            assertEquals(0, want[1].compareTo(got[1]),
                    entry.getKey() + " max_weight must be " + want[1]);
        }
    }

    @Test
    void tierOrderingIsStrictlyDescending() throws SQLException {
        try (Connection connection = open();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT tier_code, base_weight FROM weight_tier ORDER BY base_weight DESC")) {
            assertTrue(rs.next(), "weight_tier must not be empty");
            assertEquals("T3", rs.getString("tier_code"));
            assertTrue(rs.next(), "weight_tier must contain T2");
            assertEquals("T2", rs.getString("tier_code"));
            assertTrue(rs.next(), "weight_tier must contain T1");
            assertEquals("T1", rs.getString("tier_code"));
        }
    }

    @Test
    void unknownTierCodeIsRejectedByTheDatabase() throws SQLException {
        try (Connection connection = open()) {
            SQLException failure = assertThrows(SQLException.class, () -> {
                try (PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES (?, ?, ?)")) {
                    ps.setString(1, "T4");
                    ps.setBigDecimal(2, new BigDecimal("9.00"));
                    ps.setBigDecimal(3, new BigDecimal("10.00"));
                    ps.executeUpdate();
                }
            });
            assertTrue(failure.getMessage().toLowerCase().contains("ck_weight_tier_code")
                            || failure.getMessage().toLowerCase().contains("check"),
                    "unknown tier must violate the tier_code CHECK constraint, got: " + failure.getMessage());
        }
    }

    @Test
    void baseWeightAboveMaximumIsRejectedByTheDatabase() throws SQLException {
        try (Connection connection = open()) {
            SQLException failure = assertThrows(SQLException.class, () -> {
                try (PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES (?, ?, ?)")) {
                    ps.setString(1, "T1");
                    ps.setBigDecimal(2, new BigDecimal("2.00"));
                    ps.setBigDecimal(3, new BigDecimal("1.50"));
                    ps.executeUpdate();
                }
            });
            assertTrue(failure.getMessage().toLowerCase().contains("ck_weight_tier_base_le_max")
                            || failure.getMessage().toLowerCase().contains("check"),
                    "base > max must violate the base_le_max CHECK constraint, got: " + failure.getMessage());
        }
    }

    @Test
    void entityRegistryLinksToTheTierTable() throws SQLException {
        try (Connection connection = open()) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO entity_registry (entity_code, tier_code) VALUES (?, ?)")) {
                ps.setString(1, "EWO-01");
                ps.setString(2, "T3");
                assertEquals(1, ps.executeUpdate());
            }

            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT tier_code FROM entity_registry WHERE entity_code = ?")) {
                ps.setString(1, "EWO-01");
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next(), "entity_registry row must be readable");
                    assertEquals("T3", rs.getString("tier_code"));
                }
            }

            SQLException failure = assertThrows(SQLException.class, () -> {
                try (PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO entity_registry (entity_code, tier_code) VALUES (?, ?)")) {
                    ps.setString(1, "EWO-02");
                    ps.setString(2, "T9");
                    ps.executeUpdate();
                }
            });
            assertTrue(failure.getMessage().toLowerCase().contains("fk_entity_registry_tier")
                            || failure.getMessage().toLowerCase().contains("referential")
                            || failure.getMessage().toLowerCase().contains("foreign key"),
                    "unknown tier reference must violate the FK, got: " + failure.getMessage());
        }
    }

    private Connection open() throws SQLException {
        return DriverManager.getConnection(jdbcUrl, "sa", "");
    }
}
