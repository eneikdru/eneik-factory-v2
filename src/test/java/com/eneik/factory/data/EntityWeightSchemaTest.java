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
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class EntityWeightSchemaTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    @Test
    void persistsTierBaseMaxAndEffectiveWeight() throws Exception {
        try (Connection c = connect(); Statement s = c.createStatement()) {
            s.executeUpdate("INSERT INTO entity_weight (entity_id, tier, base_weight, max_weight, effective_weight) "
                    + "VALUES ('ENT-001', 'T3', 5.0, 8.0, 5.0)");
            try (ResultSet rs = s.executeQuery(
                    "SELECT tier, base_weight, max_weight, effective_weight, updated_at "
                            + "FROM entity_weight WHERE entity_id = 'ENT-001'")) {
                assertTrue(rs.next());
                assertEquals("T3", rs.getString("tier"));
                assertEquals(0, new BigDecimal("5.0").compareTo(rs.getBigDecimal("base_weight")));
                assertEquals(0, new BigDecimal("8.0").compareTo(rs.getBigDecimal("max_weight")));
                assertEquals(0, new BigDecimal("5.0").compareTo(rs.getBigDecimal("effective_weight")));
                assertTrue(rs.getTimestamp("updated_at") != null);
            }
        }
    }

    @Test
    void rejectsBaseWeightAboveMaxWeight() throws Exception {
        try (Connection c = connect(); Statement s = c.createStatement()) {
            assertThrows(SQLException.class, () -> s.executeUpdate(
                    "INSERT INTO entity_weight (entity_id, tier, base_weight, max_weight, effective_weight) "
                            + "VALUES ('ENT-002', 'T2', 5.0, 4.0, 4.0)"));
        }
    }

    @Test
    void rejectsT1MaxWeightAboveHardCeiling() throws Exception {
        try (Connection c = connect(); Statement s = c.createStatement()) {
            assertThrows(SQLException.class, () -> s.executeUpdate(
                    "INSERT INTO entity_weight (entity_id, tier, base_weight, max_weight, effective_weight) "
                            + "VALUES ('ENT-003', 'T1', 1.0, 2.0, 1.0)"));
        }
    }

    @Test
    void acceptsT1AtExactCeiling() throws Exception {
        try (Connection c = connect(); Statement s = c.createStatement()) {
            s.executeUpdate("INSERT INTO entity_weight (entity_id, tier, base_weight, max_weight, effective_weight) "
                    + "VALUES ('ENT-004', 'T1', 1.0, 1.5, 1.0)");
            try (ResultSet rs = s.executeQuery(
                    "SELECT max_weight FROM entity_weight WHERE entity_id = 'ENT-004'")) {
                assertTrue(rs.next());
                assertEquals(0, new BigDecimal("1.5").compareTo(rs.getBigDecimal("max_weight")));
            }
        }
    }

    @Test
    void historyIsAppendOnly() throws Exception {
        try (Connection c = connect(); Statement s = c.createStatement()) {
            s.executeUpdate("INSERT INTO entity_weight_history "
                    + "(entity_id, tier, base_weight, max_weight, effective_weight) "
                    + "VALUES ('ENT-005', 'T2', 2.5, 4.0, 2.5)");
            s.executeUpdate("INSERT INTO entity_weight_history "
                    + "(entity_id, tier, base_weight, max_weight, effective_weight) "
                    + "VALUES ('ENT-005', 'T2', 2.5, 4.0, 3.0)");
            try (ResultSet rs = s.executeQuery(
                    "SELECT COUNT(*) FROM entity_weight_history WHERE entity_id = 'ENT-005'")) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt(1));
            }
            assertThrows(SQLException.class, () -> s.executeUpdate(
                    "UPDATE entity_weight_history SET effective_weight = 1.0 WHERE entity_id = 'ENT-005'"));
            assertThrows(SQLException.class, () -> s.executeUpdate(
                    "DELETE FROM entity_weight_history WHERE entity_id = 'ENT-005'"));
        }
    }
}
