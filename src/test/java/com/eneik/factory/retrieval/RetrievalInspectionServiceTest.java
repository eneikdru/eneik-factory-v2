package com.eneik.factory.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/**
 * Focused tests for the retrieval inspection service. Uses a hand-rolled
 * in-memory DataSource (no H2 or other external driver) so the test compiles
 * and runs with only the JDK and JUnit on the classpath.
 */
class RetrievalInspectionServiceTest {

    @Test
    void inspectReturnsRankedSlotsWithWeightsAndTieBreak() {
        FakeDb db = new FakeDb();
        db.addRun(7L, "run-7", "weight-desc-then-slot-asc", "COMPLETED", Instant.parse("2026-01-01T00:00:00Z"));
        db.addSelection(7L, "SLOT-02", 5.0d, true, null);
        db.addSelection(7L, "SLOT-01", 2.5d, true, null);

        RetrievalInspectionService service = new RetrievalInspectionService(db.dataSource(),
                new RetrievalTelemetryRepository(db.dataSource()));

        RetrievalRunInspection inspection = service.inspect(7L);

        assertEquals(7L, inspection.runId());
        assertEquals("weight-desc-then-slot-asc", inspection.tieBreak());
        assertEquals(2, inspection.slots().size());
        assertEquals("SLOT-02", inspection.slots().get(0).slotId());
        assertEquals(5.0d, inspection.slots().get(0).effectiveWeight(), 1e-9);
        assertEquals("SLOT-01", inspection.slots().get(1).slotId());
        assertEquals(2.5d, inspection.slots().get(1).effectiveWeight(), 1e-9);
    }

    @Test
    void inspectUnknownRunThrowsNotFound() {
        FakeDb db = new FakeDb();
        RetrievalInspectionService service = new RetrievalInspectionService(db.dataSource(),
                new RetrievalTelemetryRepository(db.dataSource()));

        assertThrows(RetrievalRunNotFoundException.class, () -> service.inspect(999L));
    }

    @Test
    void historyRespectsLimitAndStableSort() {
        FakeDb db = new FakeDb();
        Instant t = Instant.parse("2026-01-01T00:00:00Z");
        db.addRun(1L, "run-1", "tb", "COMPLETED", t);
        db.addRun(2L, "run-2", "tb", "COMPLETED", t);
        db.addRun(3L, "run-3", "tb", "COMPLETED", t.plusSeconds(10));

        RetrievalInspectionService service = new RetrievalInspectionService(db.dataSource(),
                new RetrievalTelemetryRepository(db.dataSource()));

        List<RetrievalRunSummary> page = service.history(2);
        assertEquals(2, page.size());
        assertEquals(3L, page.get(0).runId());
        assertEquals(2L, page.get(1).runId());
    }

    @Test
    void historyClampsLimitToMaximum() {
        FakeDb db = new FakeDb();
        RetrievalInspectionService service = new RetrievalInspectionService(db.dataSource(),
                new RetrievalTelemetryRepository(db.dataSource()));

        assertTrue(service.history(Integer.MAX_VALUE).isEmpty());
    }

    /** Minimal in-memory DataSource backed by a JDBC proxy, no external driver. */
    private static final class FakeDb {
        private final List<Object[]> runs = new ArrayList<>();
        private final List<Object[]> selections = new ArrayList<>();

        void addRun(long id, String key, String tieBreak, String status, Instant createdAt) {
            runs.add(new Object[] {id, key, tieBreak, status, Timestamp.from(createdAt)});
        }

        void addSelection(long runId, String slotId, double weight, boolean selected, String reason) {
            selections.add(new Object[] {runId, slotId, weight, selected, reason});
        }

        DataSource dataSource() {
            return (DataSource) Proxy.newProxyInstance(
                    DataSource.class.getClassLoader(),
                    new Class<?>[] {DataSource.class},
                    (proxy, method, args) -> {
                        if ("getConnection".equals(method.getName())) {
                            return connection();
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
        }

        private Connection connection() {
            InvocationHandler handler = (proxy, method, args) -> {
                switch (method.getName()) {
                    case "prepareStatement":
                        return preparedStatement((String) args[0]);
                    case "getAutoCommit":
                        return true;
                    case "setAutoCommit":
                    case "commit":
                    case "rollback":
                    case "close":
                        return null;
                    default:
                        throw new UnsupportedOperationException(method.getName());
                }
            };
            return (Connection) Proxy.newProxyInstance(
                    Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, handler);
        }

        private PreparedStatement preparedStatement(String sql) {
            List<Object> params = new ArrayList<>();
            InvocationHandler handler = (proxy, method, args) -> {
                switch (method.getName()) {
                    case "setLong":
                    case "setInt":
                    case "setDouble":
                    case "setBoolean":
                    case "setString":
                    case "setTimestamp":
                        params.add(args[1]);
                        return null;
                    case "executeQuery":
                        return resultSet(sql, params);
                    case "executeUpdate":
                        return 0;
                    case "addBatch":
                    case "close":
                        return null;
                    case "executeBatch":
                        return new int[0];
                    default:
                        throw new UnsupportedOperationException(method.getName());
                }
            };
            return (PreparedStatement) Proxy.newProxyInstance(
                    PreparedStatement.class.getClassLoader(),
                    new Class<?>[] {PreparedStatement.class}, handler);
        }

        private ResultSet resultSet(String sql, List<Object> params) {
            List<Object[]> rows = new ArrayList<>();
            if (sql.contains("FROM retrieval_run WHERE id = ?")) {
                long id = ((Number) params.get(0)).longValue();
                for (Object[] r : runs) {
                    if (((Number) r[0]).longValue() == id) {
                        rows.add(r);
                    }
                }
            } else if (sql.contains("FROM retrieval_run")) {
                List<Object[]> sorted = new ArrayList<>(runs);
                sorted.sort((a, b) -> {
                    int c = ((Timestamp) b[4]).compareTo((Timestamp) a[4]);
                    return c != 0 ? c : Long.compare(((Number) b[0]).longValue(), ((Number) a[0]).longValue());
                });
                int limit = ((Number) params.get(0)).intValue();
                for (int i = 0; i < Math.min(limit, sorted.size()); i++) {
                    rows.add(sorted.get(i));
                }
            } else if (sql.contains("FROM retrieval_selection")) {
                long runId = ((Number) params.get(0)).longValue();
                for (Object[] s : selections) {
                    if (((Number) s[0]).longValue() == runId) {
                        rows.add(s);
                    }
                }
                rows.sort((a, b) -> {
                    int c = Double.compare(((Number) b[2]).doubleValue(), ((Number) a[2]).doubleValue());
                    return c != 0 ? c : ((String) a[1]).compareTo((String) b[1]);
                });
            }
            return resultSetProxy(rows);
        }

        private ResultSet resultSetProxy(List<Object[]> rows) {
            int[] cursor = {-1};
            InvocationHandler handler = (proxy, method, args) -> {
                switch (method.getName()) {
                    case "next":
                        cursor[0]++;
                        return cursor[0] < rows.size();
                    case "getLong":
                        return ((Number) rows.get(cursor[0])[0]).longValue();
                    case "getString":
                        return columnString(rows.get(cursor[0]), (String) args[0]);
                    case "getDouble":
                        return ((Number) rows.get(cursor[0])[2]).doubleValue();
                    case "getBoolean":
                        return (Boolean) rows.get(cursor[0])[3];
                    case "getTimestamp":
                        return (Timestamp) rows.get(cursor[0])[4];
                    case "close":
                        return null;
                    default:
                        throw new UnsupportedOperationException(method.getName());
                }
            };
            return (ResultSet) Proxy.newProxyInstance(
                    ResultSet.class.getClassLoader(), new Class<?>[] {ResultSet.class}, handler);
        }

        private static String columnString(Object[] row, String column) {
            switch (column) {
                case "run_key":
                    return (String) row[1];
                case "tie_break":
                    return (String) row[2];
                case "status":
                    return (String) row[3];
                case "slot_id":
                    return (String) row[1];
                case "failure_reason":
                    return (String) row[4];
                default:
                    throw new UnsupportedOperationException(column);
            }
        }
    }
}
