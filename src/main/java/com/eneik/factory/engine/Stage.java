package com.eneik.factory.engine;

/**
 * Ordered stages of a run. The ordinal defines the resume point: a run resumes
 * from the first stage that has not been recorded as successfully completed.
 */
public enum Stage {
    PREPARE,
    EXECUTE,
    FINALIZE
}
