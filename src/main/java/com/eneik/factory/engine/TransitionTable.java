package com.eneik.factory.engine;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Pure, side-effect-free definition of the legal state machine transitions.
 *
 * <p>Every transition not present in this table is illegal and must be
 * rejected by {@link OrchestrationEngine}. Keeping the table pure makes the
 * legal/illegal matrix directly unit-testable without any I/O.
 */
public final class TransitionTable {

    private static final Map<RunState, Set<RunState>> LEGAL;

    static {
        Map<RunState, Set<RunState>> table = new EnumMap<>(RunState.class);
        table.put(RunState.PENDING, EnumSet.of(RunState.RUNNING, RunState.FAILED));
        table.put(RunState.RUNNING, EnumSet.of(RunState.RETRYING, RunState.COMPLETED, RunState.FAILED));
        table.put(RunState.RETRYING, EnumSet.of(RunState.RUNNING, RunState.FAILED));
        table.put(RunState.COMPLETED, EnumSet.noneOf(RunState.class));
        table.put(RunState.FAILED, EnumSet.noneOf(RunState.class));
        LEGAL = Collections.unmodifiableMap(table);
    }

    private TransitionTable() {
    }

    public static boolean isLegal(RunState from, RunState to) {
        if (from == null || to == null) {
            return false;
        }
        return LEGAL.getOrDefault(from, EnumSet.noneOf(RunState.class)).contains(to);
    }

    public static Set<RunState> successors(RunState from) {
        return Collections.unmodifiableSet(
                LEGAL.getOrDefault(from, EnumSet.noneOf(RunState.class)));
    }
}
