package com.eneik.factory.orchestration;

/**
 * Executes one attempt of a named stage. Implementations must be side-effect free
 * with respect to run state; the engine owns all state transitions.
 */
@FunctionalInterface
public interface StageExecutor {

    StageOutcome execute(String stageName, int attemptNumber);
}
