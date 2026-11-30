package com.eneik.factory.orchestration;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The single authority for run and stage transitions.
 *
 * <p>Any transition not declared here is rejected with {@link IllegalTransitionException}
 * before the caller persists anything.</p>
 */
public final class OrchestrationStateMachine {

    private static final Map<RunStatus, Set<RunStatus>> RUN_TRANSITIONS;
    private static final Map<StageStatus, Set<StageStatus>> STAGE_TRANSITIONS;

    static {
        Map<RunStatus, Set<RunStatus>> run = new EnumMap<>(RunStatus.class);
        run.put(RunStatus.PENDING, EnumSet.of(RunStatus.RUNNING));
        run.put(RunStatus.RUNNING, EnumSet.of(RunStatus.COMPLETED, RunStatus.FAILED));
        run.put(RunStatus.COMPLETED, EnumSet.noneOf(RunStatus.class));
        run.put(RunStatus.FAILED, EnumSet.noneOf(RunStatus.class));
        RUN_TRANSITIONS = Collections.unmodifiableMap(run);

        Map<StageStatus, Set<StageStatus>> stage = new EnumMap<>(StageStatus.class);
        stage.put(StageStatus.PENDING, EnumSet.of(StageStatus.RUNNING));
        stage.put(StageStatus.RUNNING, EnumSet.of(StageStatus.SUCCEEDED, StageStatus.FAILED));
        stage.put(StageStatus.SUCCEEDED, EnumSet.noneOf(StageStatus.class));
        stage.put(StageStatus.FAILED, EnumSet.noneOf(StageStatus.class));
        STAGE_TRANSITIONS = Collections.unmodifiableMap(stage);
    }

    private OrchestrationStateMachine() {
    }

    public static void requireRunTransition(RunStatus from, RunStatus to) {
        if (!RUN_TRANSITIONS.getOrDefault(from, Collections.emptySet()).contains(to)) {
            throw new IllegalTransitionException("run", String.valueOf(from), String.valueOf(to));
        }
    }

    public static void requireStageTransition(StageStatus from, StageStatus to) {
        if (!STAGE_TRANSITIONS.getOrDefault(from, Collections.emptySet()).contains(to)) {
            throw new IllegalTransitionException("stage", String.valueOf(from), String.valueOf(to));
        }
    }
}
