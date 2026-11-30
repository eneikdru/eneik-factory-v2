package com.eneik.ontology.registry;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;

/**
 * Durable storage for the ontology entity registry.
 *
 * <p>Writes are idempotent: {@code ON CONFLICT (entity_code) DO UPDATE} makes a
 * second ingestion of the same catalogue converge to identical state without
 * creating duplicate rows. Reads are ordered by {@code entity_code} so slot
 * queries are deterministic.
 *
 * <p>Only codes are ever written or read; no real name crosses this boundary.
 */
public final class OntologyRegistryRepository {

    private static final String UPSERT_SQL =
            "INSERT INTO ontology_entity_registry "
            + "(entity_code, slot_code, tier, base_weight, max_weight, catalogue_source) "
            + "VALUES (?, ?, ?, ?, ?, ?) "
            + "ON CONFLICT (entity_code) DO UPDATE SET "
            + "slot_code = EXCLUDED.slot_code, "
            + "tier = EXCLUDED.tier, "
            + "base_weight = EXCLUDED.base_weight, "
            + "max_weight = EXCLUDED.max_weight, "
            + "catalogue_source = EXCLUDED.catalogue_source";

    private static final String SELECT_BY_SLOT_SQL =
            "SELECT entity_code, slot_code, tier, base_weight, max_weight "
            + "FROM ontology_entity_registry WHERE slot_code = ? ORDER BY entity_code";

    private static final String COUNT_SQL = "SELECT COUNT(*) FROM ontology_entity_registry";

    private final DataSource dataSource;

    public OntologyRegistryRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * Persists every entity of the registry in a single transaction.
     *
     * <p>Atomicity: either all rows are written or none are. Idempotency: a
     * repeated call with the same registry leaves the table unchanged.
     */
    public void store(OntologyRegistry registry, String catalogueSource) {
        try (Connection connection = dataSource.getConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement(UPSERT_SQL)) {
                for (String code : registry.codes()) {
                    OntologyEntity entity = registry.byCode(code);
                    statement.setString(1, entity.code());
                    statement.setString(2, entity.slot());
                    statement.setString(3, tierOf(entity));
                    statement.setDouble(4, entity.baseWeight());
                    statement.setDouble(5, entity.maxWeight());
                    statement.setString(6, catalogueSource);
                    statement.addBatch();
                }
                statement.executeBatch();
                connection.commit();
            } catch (SQLException failure) {
                connection.rollback();
                throw new OntologyIngestionException(
                        "STORAGE_FAILURE", "catalogue=" + catalogueSource, "persisting registry failed");
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException failure) {
            throw new OntologyIngestionException(
                    "STORAGE_FAILURE", "catalogue=" + catalogueSource, "could not obtain connection");
        }
    }

    /** Members of a slot, ordered by entity code. */
    public List<OntologyEntity> findBySlot(String slot) {
        List<OntologyEntity> members = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(SELECT_BY_SLOT_SQL)) {
            statement.setString(1, slot);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    members.add(new OntologyEntity(
                            rows.getString("entity_code"),
                            rows.getString("slot_code"),
                            rows.getDouble("base_weight"),
                            rows.getDouble("max_weight")));
                }
            }
        } catch (SQLException failure) {
            throw new OntologyIngestionException(
                    "STORAGE_FAILURE", "slot=" + slot, "reading slot members failed");
        }
        return members;
    }

    public long count() {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(COUNT_SQL);
                ResultSet rows = statement.executeQuery()) {
            rows.next();
            return rows.getLong(1);
        } catch (SQLException failure) {
            throw new OntologyIngestionException(
                    "STORAGE_FAILURE", "count", "counting registry rows failed");
        }
    }

    private static String tierOf(OntologyEntity entity) {
        if (entity.maxWeight() <= 1.5d) {
            return "T1";
        }
        if (entity.maxWeight() <= 4.0d) {
            return "T2";
        }
        return "T3";
    }
}
