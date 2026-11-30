package com.eneik.factory.v2.orchestration;

/**
 * A single executable stage of a run.
 *
 * <p>Implementations must be deterministic with respect to their inputs; any
 * nondeterministic source must be injected by the caller so tests can seed it.
 */
@FunctionalInterface
public interface Stage {

    /**
     * Executes the stage once.
     *
     * @throws StageFailureException when this attempt fails
     */
    void execute() throws StageFailureException;
}
