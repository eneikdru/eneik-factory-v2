package com.eneik.factory.evidence;

import java.util.Objects;

/**
 * Read-side helper for calibration queries.
 *
 * <p>Calibration must only consume evidence produced inside a complete
 * configuration window: a window whose {@code closed_at} is set. An open window
 * is still accumulating dispatches, so its rows are not yet a stable baseline.</p>
 */
public final class EvidenceQuery {

    /**
     * SQL selecting dispatch attempts that belong to a complete configuration
     * window. Parameter 1 is the configuration version.
     */
    public static final String COMPLETE_WINDOW_DISPATCHES =
            "SELECT a.attempt_id, a.task_identity, a.worker_id, a.config_version, "
                    + "a.attempt_no, a.started_at, a.finished_at, a.duration_millis, a.outcome "
                    + "FROM evidence_dispatch_attempt a "
                    + "JOIN evidence_configuration_window w ON w.config_version = a.config_version "
                    + "WHERE a.config_version = ? AND w.closed_at IS NOT NULL "
                    + "ORDER BY a.started_at, a.attempt_no";

    private EvidenceQuery() {
    }

    /**
     * Returns true when the supplied window is complete and therefore usable as
     * calibration evidence.
     */
    public static boolean isCompleteWindow(ConfigurationWindow window) {
        Objects.requireNonNull(window, "window");
        return window.closedAt() != null;
    }

    /** Immutable view of a configuration window row. */
    public record ConfigurationWindow(
            String configVersion,
            java.time.Instant openedAt,
            java.time.Instant closedAt) {

        public ConfigurationWindow {
            Objects.requireNonNull(configVersion, "configVersion");
            Objects.requireNonNull(openedAt, "openedAt");
            if (closedAt != null && closedAt.isBefore(openedAt)) {
                throw new IllegalArgumentException("closedAt must not precede openedAt");
            }
        }
    }
}
