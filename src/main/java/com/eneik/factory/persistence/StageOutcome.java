package com.eneik.factory.persistence;

/** Outcome of a single stage execution, as recorded in the authoritative history. */
public enum StageOutcome {
    SUCCEEDED,
    FAILED,
    SKIPPED
}
