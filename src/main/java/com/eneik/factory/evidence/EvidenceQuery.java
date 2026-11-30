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
            "SELECT a.id, t.task_identity, a.worker_id, w.configuration_version, "
                    + "a.attempt_number, a.started_at, a.finished_at, a.duration_millis, a.outcome "
                    + "FROM measurement_dispatch_attempt a "
                    + "JOIN measurement_configuration_window w ON w.id = a.configuration_window_id "
                    + "JOIN measurement_task_identity t ON t.id = a.task_identity_id "
                    + "WHERE w.configuration_version = ? AND w.closed_at IS NOT NULL "
                    + "ORDER BY a.started_at, a.attempt_number";

    /**
     * SQL selecting both arms of a Shadow A/B run. Parameter 1 is the
     * correlation id. The task input reference is joined from the shared task
     * identity, which is what proves both arms saw identical input.
     */
    public static final String AB_ARMS_BY_CORRELATION =
            "SELECT o.correlation_id, o.ab_arm, o.dispatch_attempt_id, o.outcome, "
                    + "t.task_input_ref "
                    + "FROM measurement_ab_arm_outcome o "
                    + "JOIN measurement_dispatch_attempt a ON a.id = o.dispatch_attempt_id "
                    + "JOIN measurement_task_identity t ON t.id = a.task_identity_id "
                    + "WHERE o.correlation_id = ? "
                    + "ORDER BY o.ab_arm";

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
