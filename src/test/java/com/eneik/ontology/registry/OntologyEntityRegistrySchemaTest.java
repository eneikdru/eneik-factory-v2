package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Storage-layer contract test for the coded ontology entity registry.
 *
 * <p>Proves the invariants the downstream lookup path depends on:
 *
 * <ul>
 *   <li>codes are unique and match {@code ENT-\d{3}};
 *   <li>every record is bound to exactly one slot in {@code SLOT-00..SLOT-12};
 *   <li>no column can carry a free-text real name (coded fields only);
 *   <li>re-applying the schema and re-inserting the same catalogue is idempotent.
 * </ul>
 *
 * <p>The migration under test is {@code V20261129231506472__create_ontology_entity_registry.sql}.
 * It is loaded from the classpath and executed against an in-memory H2 database so the
 * assertions run against the real DDL, not a hand-written copy of it.
 */
class OntologyEntityRegistrySchemaTest {

    private static final String MIGRATION_RESOURCE =
            "db/migration/V20261129231506472__create_ontology_entity_registry.sql";

    private static final Pattern CODE_PATTERN = Pattern.compile("^ENT-\\d{3}$");
    private static final Pattern SLOT_PATTERN = Pattern.compile("^SLOT-(0[0-9]|1[0-2])$");

    private Connection connection;

    @BeforeEach
    void openDatabase() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:ontology_registry;DB_CLOSE_DELAY=-1");
        connection.setAutoCommit(true);
    }

    @AfterEach
    void closeDatabase() throws SQLException {
        if (connection != null) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("DROP ALL OBJECTS");
            }
            connection.close();
        }
    }

    @Test
    @DisplayName("migration creates the ontology entity registry table with coded-only columns")
    void migrationCreatesCodedOnlyTable() throws Exception {
        applyMigration();

        List<String> columns = columnNames("ONTOLOGY_ENTITY_REGISTRY");
        assertFalse(columns.isEmpty(), "ontology entity registry table must exist after migration");

        assertTrue(columns.contains("ENTITY_CODE"), "registry must key on ENTITY_CODE, found: " + columns);
        assertTrue(columns.contains("SLOT_CODE"), "registry must bind each entity to SLOT_CODE, found: " + columns);

        for (String column : columns) {
            String lower = column.toLowerCase(Locale.ROOT);
            assertFalse(
                    lower.contains("name") || lower.contains("label") || lower.contains("title"),
                    "coded-only registry must not persist a free-text name column, found: " + column);
        }
    }

    @Test
    @DisplayName("entity codes are unique and match ENT-xxx")
    void entityCodesAreUniqueAndWellFormed() throws Exception {
        applyMigration();

        insertEntity("ENT-001", "SLOT-00");
        insertEntity("ENT-002", "SLOT-01");

        assertThrows(
                SQLException.class,
                () -> insertEntity("ENT-001", "SLOT-02"),
                "duplicate ENT code must be rejected by the storage layer");

        List<String> codes = querySingleColumn("SELECT ENTITY_CODE FROM ONTOLOGY_ENTITY_REGISTRY ORDER BY ENTITY_CODE");
        assertEquals(List.of("ENT-001", "ENT-002"), codes);
        for (String code : codes) {
            assertTrue(CODE_PATTERN.matcher(code).matches(), "code must match ENT-xxx, got: " + code);
        }
    }

    @Test
    @DisplayName("every record is bound to exactly one slot in SLOT-00..SLOT-12")
    void everyRecordIsBoundToOneSlot() throws Exception {
        applyMigration();

        insertEntity("ENT-001", "SLOT-00");
        insertEntity("ENT-002", "SLOT-12");

        List<String> slots = querySingleColumn("SELECT SLOT_CODE FROM ONTOLOGY_ENTITY_REGISTRY ORDER BY ENTITY_CODE");
        assertEquals(2, slots.size(), "each entity must carry exactly one slot binding");
        for (String slot : slots) {
            assertTrue(SLOT_PATTERN.matcher(slot).matches(), "slot must match SLOT-00..SLOT-12, got: " + slot);
        }

        assertThrows(
                SQLException.class,
                () -> insertEntity("ENT-003", "SLOT-13"),
                "slot outside SLOT-00..SLOT-12 must be rejected");
    }

    @Test
    @DisplayName("re-applying the migration and re-inserting the same catalogue is idempotent")
    void reingestionIsIdempotent() throws Exception {
        applyMigration();
        insertEntity("ENT-001", "SLOT-00");
        insertEntity("ENT-002", "SLOT-01");
        List<String> firstState = querySingleColumn(
                "SELECT ENTITY_CODE || ':' || SLOT_CODE FROM ONTOLOGY_ENTITY_REGISTRY ORDER BY ENTITY_CODE");

        applyMigration();
        insertEntity("ENT-001", "SLOT-00");
        insertEntity("ENT-002", "SLOT-01");
        List<String> secondState = querySingleColumn(
                "SELECT ENTITY_CODE || ':' || SLOT_CODE FROM ONTOLOGY_ENTITY_REGISTRY ORDER BY ENTITY_CODE");

        assertEquals(firstState, secondState, "re-ingestion must not change registry state");
        assertEquals(2, secondState.size(), "re-ingestion must not create duplicate records");
    }

    @Test
    @DisplayName("querying by slot returns members by code in deterministic order")
    void slotQueryIsDeterministic() throws Exception {
        applyMigration();

        insertEntity("ENT-003", "SLOT-05");
        insertEntity("ENT-001", "SLOT-05");
        insertEntity("ENT-002", "SLOT-05");

        List<String> members = querySingleColumn(
                "SELECT ENTITY_CODE FROM ONTOLOGY_ENTITY_REGISTRY WHERE SLOT_CODE = 'SLOT-05' ORDER BY ENTITY_CODE");
        assertEquals(List.of("ENT-001", "ENT-002", "ENT-003"), members);
    }

    private void applyMigration() throws IOException, SQLException {
        String sql = readMigration();
        try (Statement statement = connection.createStatement()) {
            for (String statementText : splitStatements(sql)) {
                statement.execute(statementText);
            }
        }
    }

    private String readMigration() throws IOException {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(MIGRATION_RESOURCE)) {
            if (stream == null) {
                throw new IOException("migration not found on classpath: " + MIGRATION_RESOURCE);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<String> splitStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : sql.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                continue;
            }
            current.append(line).append('\n');
            if (trimmed.endsWith(";")) {
                statements.add(current.toString().trim());
                current.setLength(0);
            }
        }
        if (current.toString().trim().length() > 0) {
            statements.add(current.toString().trim());
        }
        return statements;
    }

    private void insertEntity(String entityCode, String slotCode) throws SQLException {
        String sql = "INSERT INTO ONTOLOGY_ENTITY_REGISTRY (ENTITY_CODE, SLOT_CODE) VALUES ('"
                + entityCode + "', '" + slotCode + "')";
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    private List<String> columnNames(String table) throws SQLException {
        List<String> columns = new ArrayList<>();
        try (ResultSet resultSet = connection.getMetaData().getColumns(null, null, table, null)) {
            while (resultSet.next()) {
                columns.add(resultSet.getString("COLUMN_NAME").toUpperCase(Locale.ROOT));
            }
        }
        return columns;
    }

    private List<String> querySingleColumn(String sql) throws SQLException {
        List<String> values = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                values.add(resultSet.getString(1));
            }
        }
        return values;
    }
}
