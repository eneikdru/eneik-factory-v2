package com.eneik.factory.persistence;

/**
 * Raised when a compare-and-swap on a run row loses: another writer advanced the run first.
 *
 * <p>This is a normal, expected outcome under concurrency and must never be swallowed into a
 * silent success - the caller has to re-read and decide.
 */
public class ConcurrentTransitionException extends RuntimeException {

    public ConcurrentTransitionException(String runId, long expectedVersion) {
        super("Concurrent modification of run " + runId + " at version " + expectedVersion);
    }
}
