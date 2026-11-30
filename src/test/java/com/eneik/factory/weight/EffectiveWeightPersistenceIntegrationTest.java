package com.eneik.factory.weight;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Integration verification of the persistence layer for effective weights.
 *
 * <p>Tarski T-scheme: a stored weight is "correct" if and only if it equals the
 * value recomputed by the canonical calculator. A schema that accepts an
 * over-ceiling value would make the stored claim true by fiat, so the constraint
 * itself is falsified here with a direct insert attempt.
 *
 * <p>Runs against an in-memory H2 database with the same DDL shape as the
 * production migration, so no external service is required in CI.
 */
class EffectiveWeightPersistenceIntegrationTest {

    private static final double EPSILON = 1e-9d;

    private final EffectiveWeightCalculator calculator = new EffectiveWeightCalculator();
    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:weights;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS effective_weight");
            statement.execute(
                    "CREATE TABLE effective_weight ("
                            + " id BIGINT PRIMARY KEY,"
                            + " entity_code VARCHAR(16) NOT NULL,"
                            + " tier VARCHAR(2) NOT NULL,"
                            + " multiplier DOUBLE PRECISION NOT NULL,"
                            + " effective_weight DOUBLE PRECISION NOT NULL,"
                            + " CONSTRAINT ck_effective_weight_non_negative CHECK (effective_weight >= 0),"
                            + " CONSTRAINT ck_effective_weight_t1 CHECK (tier <> 'T1' OR effective_weight <= 1.5),"
                            + " CONSTRAINT ck_effective_weight_t2 CHECK (tier <> 'T2' OR effective_weight <= 4.0),"
                            + " CONSTRAINT ck_effective_weight_t3 CHECK (tier <> 'T3' OR effective_weight <= 8.0)"
                            + ")");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    @DisplayName("stored effective weight matches the recomputed value for every tier")
    void storedWeightMatchesRecomputedValue() throws SQLException {
        double[] multipliers = {0.0d, 0.25d, 1.0d, 1.4d, 2.0d, 3.0d, 10.0d, 1_000.0d};
        long id = 1L;
        for (Tier tier : Tier.values()) {
            for (double multiplier : multipliers) {
                double expected = calculator.compute(tier, multiplier);
                insert(id, "ENT-" + id, tier, multiplier, expected);

                double stored = readEffectiveWeight(id);
                assertThat(stored)
                        .as("tier=%s multiplier=%s", tier, multiplier)
                        .isCloseTo(expected, Offset.offset(EPSILON));
                assertThat(stored).isLessThanOrEqualTo(tier.ceiling() + EPSILON);
                id++;
            }
        }
    }

    @Test
    @DisplayName("schema rejects an over-ceiling insert for T1")
    void schemaRejectsOverCeilingT1() {
        assertThatThrownBy(() -> insert(100L, "ENT-100", Tier.T1, 10.0d, 1.6d))
                .isInstanceOf(SQLException.class);
    }

    @Test
    @DisplayName("schema rejects an over-ceiling insert for T2")
    void schemaRejectsOverCeilingT2() {
        assertThatThrownBy(() -> insert(101L, "ENT-101", Tier.T2, 10.0d, 4.1d))
                .isInstanceOf(SQLException.class);
    }

    @Test
    @DisplayName("schema rejects an over-ceiling insert for T3")
    void schemaRejectsOverCeilingT3() {
        assertThatThrownBy(() -> insert(102L, "ENT-102", Tier.T3, 10.0d, 8.1d))
                .isInstanceOf(SQLException.class);
    }

    @Test
    @DisplayName("schema rejects a negative effective weight")
    void schemaRejectsNegativeWeight() {
        assertThatThrownBy(() -> insert(103L, "ENT-103", Tier.T1, 1.0d, -0.1d))
                .isInstanceOf(SQLException.class);
    }

    @Test
    @DisplayName("ordering by effective weight places T3 above T2 above T1 for comparable items")
    void orderingPlacesT3AboveT2AboveT1() throws SQLException {
        insert(200L, "ENT-200", Tier.T1, 1.0d, calculator.compute(Tier.T1, 1.0d));
        insert(201L, "ENT-201", Tier.T2, 1.0d, calculator.compute(Tier.T2, 1.0d));
        insert(202L, "ENT-202", Tier.T3, 1.0d, calculator.compute(Tier.T3, 1.0d));

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT tier FROM effective_weight ORDER BY effective_weight DESC")) {
            try (ResultSet resultSet = statement.executeQuery()) {
                assertThat(resultSet.next()).isTrue();
                assertThat(resultSet.getString(1)).isEqualTo("T3");
                assertThat(resultSet.next()).isTrue();
                assertThat(resultSet.getString(1)).isEqualTo("T2");
                assertThat(resultSet.next()).isTrue();
                assertThat(resultSet.getString(1)).isEqualTo("T1");
            }
        }
    }

    private void insert(long id, String entityCode, Tier tier, double multiplier, double effectiveWeight)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO effective_weight (id, entity_code, tier, multiplier, effective_weight)"
                        + " VALUES (?, ?, ?, ?, ?)")) {
            statement.setLong(1, id);
            statement.setString(2, entityCode);
            statement.setString(3, tier.name());
            statement.setDouble(4, multiplier);
            statement.setDouble(5, effectiveWeight);
            statement.executeUpdate();
        }
    }

    private double readEffectiveWeight(long id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT effective_weight FROM effective_weight WHERE id = ?")) {
            statement.setLong(1, id);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertThat(resultSet.next()).isTrue();
                return resultSet.getDouble(1);
            }
        }
    }
}
