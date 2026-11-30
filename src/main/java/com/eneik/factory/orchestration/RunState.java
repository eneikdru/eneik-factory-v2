package com.eneik.factory.orchestration;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The run state machine. Terminal states are absorbing: no transition leaves them.
 */
public enum RunState {
    PENDING,
    RUNNING,
    SUCCEEDED,
    FAILED;

    private static final Map<RunState, Set<RunState>> ALLOWED = Map.of(
            PENDING, EnumSet.of(RUNNING),
            RUNNING, EnumSet.of(SUCCEEDED, FAILED),
            SUCCEEDED, Collections.emptySet(),
            FAILED, Collections.emptySet());

    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED;
    }

    public boolean canTransitionTo(RunState target) {
        if (target == null) {
            return false;
        }
        return ALLOWED.getOrDefault(this, Collections.emptySet()).contains(target);
    }
}
