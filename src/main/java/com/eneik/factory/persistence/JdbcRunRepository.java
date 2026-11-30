package com.eneik.factory.persistence;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.transaction.annotation.Transactional;

/**
 * JDBC implementation of {@link RunRepository}.
 *
 * <p>Every state change is an atomically-guarded UPDATE with an optimistic version predicate, so a
 * concurrent writer can never resurrect or duplicate a finished stage. The transition insert and
 * the run pointer update share one transaction: a crash cannot leave a recorded transition without
 * its run pointer, nor a pointer without its transition.
 */
public class JdbcRunRepository implements RunRepository {

    private static final String INSERT_RUN =
            "INSERT INTO run (id, status, current_stage, last_success_stage, stall_reason, version,"
                    + " heartbeat_at, created_at, updated_at)"
                    + " VALUES (?, ?, NULL, NULL, NULL, 0, ?, ?, ?)";

    private static final String SELECT_RUN =
            "SELECT id, status, current_stage, last_success_stage, stall_reason, version, heartbeat_at"
                    + " FROM run WHERE id = ?";

    private static final String CAS_ADVANCE_RUN =
            "UPDATE run SET current_stage = ?, last_success_stage = ?, version = version + 1,"
                    + " heartbeat_at = ?, updated_at = ?"
                    + " WHERE id = ? AND version = ? AND status = 'RUNNING'";

    private static final String CAS_HEARTBEAT =
            "UPDATE run SET heartbeat_at = ?, updated_at = ?"
                    + " WHERE id = ? AND status = 'RUNNING'";

    private static final String CAS_STALL =
            "UPDATE run SET status = 'STALLED', stall_reason = ?, version = version + 1,"
                    + " updated_at = ?"
                    + " WHERE id = ? AND status = 'RUNNING' AND heartbeat_at < ?";

    private static final String SELECT_STALLED_CANDIDATES =
            "SELECT id FROM run WHERE status = 'RUNNING' AND heartbeat_at < ?";

    private static final String INSERT_TRANSITION =
            "INSERT INTO stage_transition (id, run_id, stage, outcome, duration_ms, sequence_no,"
                    + " recorded_at) VALUES (?, ?, ?, ?, ?, ?, ?)";

    private static final String NEXT_SEQUENCE =
            "SELECT COALESCE(MAX(sequence_no), 0) + 1 FROM stage_transition WHERE run_id = ?";

    private static final String SELECT_HISTORY =
            "SELECT id, run_id, stage, outcome, duration_ms, sequence_no, recorded_at"
                    + " FROM stage_transition WHERE run_id = ? ORDER BY sequence_no ASC";

    private static final String SELECT_LAST_SUCCESS =
            "SELECT stage FROM stage_transition WHERE run_id = ? AND outcome = 'SUCCEEDED'"
                    + " ORDER BY sequence_no DESC LIMIT 1";

    private static final RowMapper<RunRecord> RUN_MAPPER = (rs, rowNum) -> new RunRecord(
            rs.getString("id"),
            RunStatus.valueOf(rs.getString("status")),
            rs.getString("current_stage"),
            rs.getString("last_success_stage"),
            rs.getString("stall_reason"),
            rs.getLong("version"),
            toInstant(rs.getTimestamp("heartbeat_at")));

    private static final RowMapper<StageTransition> TRANSITION_MAPPER = (rs, rowNum) ->
            new StageTransition(
                    rs.getLong("id"),
                    rs.getString("run_id"),
                    rs.getString("stage"),
                    StageOutcome.valueOf(rs.getString("outcome")),
                    rs.getLong("duration_ms"),
                    rs.getInt("sequence_no"),
                    toInstant(rs.getTimestamp("recorded_at")));

    private final JdbcTemplate jdbcTemplate;

    public JdbcRunRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public RunRecord createRun(String runId, Instant now) {
        Timestamp ts = Timestamp.from(now);
        jdbcTemplate.update(INSERT_RUN, runId, RunStatus.RUNNING.name(), ts, ts, ts);
        return findRun(runId).orElseThrow(
                () -> new IllegalStateException("run vanished after insert: " + runId));
    }

    @Override
    public Optional<RunRecord> findRun(String runId) {
        List<RunRecord> rows = jdbcTemplate.query(SELECT_RUN, RUN_MAPPER, runId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    @Transactional
    public RunRecord recordTransition(
            String runId,
            long expectedVersion,
            String stage,
            StageOutcome outcome,
            long durationMs,
            Instant now) {
        if (durationMs < 0) {
            throw new IllegalArgumentException("durationMs must be >= 0");
        }
        Timestamp ts = Timestamp.from(now);
        String lastSuccess = outcome == StageOutcome.SUCCEEDED ? stage : null;

        int updated = jdbcTemplate.update(
                CAS_ADVANCE_RUN,
                stage,
                lastSuccess,
                ts,
                ts,
                runId,
                expectedVersion);
        if (updated != 1) {
            throw new ConcurrentTransitionException(runId, expectedVersion);
        }

        Integer nextSequence = jdbcTemplate.queryForObject(NEXT_SEQUENCE, Integer.class, runId);
        int sequenceNo = nextSequence == null ? 1 : nextSequence;

        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    INSERT_TRANSITION, new String[] {"id"});
            ps.setLong(1, 0L);
            ps.setString(2, runId);
            ps.setString(3, stage);
            ps.setString(4, outcome.name());
            ps.setLong(5, durationMs);
            ps.setInt(6, sequenceNo);
            ps.setTimestamp(7, ts);
            return ps;
        }, keyHolder);

        return findRun(runId).orElseThrow(
                () -> new IllegalStateException("run vanished after transition: " + runId));
    }

    @Override
    public boolean heartbeat(String runId, Instant now) {
        Timestamp ts = Timestamp.from(now);
        return jdbcTemplate.update(CAS_HEARTBEAT, ts, ts, runId) == 1;
    }

    @Override
    @Transactional
    public List<String> markStalledRuns(Instant now, Duration timeout) {
        Instant cutoff = now.minus(timeout);
        Timestamp cutoffTs = Timestamp.from(cutoff);
        Timestamp nowTs = Timestamp.from(now);

        List<String> candidates = jdbcTemplate.query(
                SELECT_STALLED_CANDIDATES, (rs, rowNum) -> rs.getString("id"), cutoffTs);

        List<String> stalled = new ArrayList<>();
        for (String runId : candidates) {
            String reason = "no heartbeat since " + cutoff;
            int updated = jdbcTemplate.update(CAS_STALL, reason, nowTs, runId, cutoffTs);
            if (updated == 1) {
                stalled.add(runId);
            }
        }
        return stalled;
    }

    @Override
    public List<StageTransition> history(String runId) {
        return jdbcTemplate.query(SELECT_HISTORY, TRANSITION_MAPPER, runId);
    }

    @Override
    public Optional<String> lastSuccessfulStage(String runId) {
        List<String> rows = jdbcTemplate.query(
                SELECT_LAST_SUCCESS, (rs, rowNum) -> rs.getString("stage"), runId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
