package com.eneik.factory.orchestration;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Run lifecycle states and the single legal transition table.
 *
 * <p>RIGID-DESIGNATOR: this enum is the only place a run's legal transitions are declared.
 * Terminal states have no outgoing edges, so a finished run can never be resurrected.
 */
public enum RunState {
    PENDING,
    RUNNING,
    SUCCEEDED,
    FAILED;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED;
    }

    public Set<RunState> allowedNext() {
        switch (this) {
            case PENDING:
                return Collections.unmodifiableSet(EnumSet.of(RUNNING, FAILED));
            case RUNNING:
                return Collections.unmodifiableSet(EnumSet.of(SUCCEEDED, FAILED));
            case SUCCEEDED:
            case FAILED:
            default:
                return Collections.emptySet();
        }
    }

    public boolean canTransitionTo(RunState next) {
        return next != null && allowedNext().contains(next);
    }
}
